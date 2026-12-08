use std::{process::Command, time::Duration};

use chrono::Utc;
use clap::{Parser, Subcommand};
use lapin::{
    options::BasicPublishOptions, BasicProperties, Connection, ConnectionProperties,
};
use reqwest::Client;
use serde_json::{json, Value};
use uuid::Uuid;

#[derive(Parser, Debug)]
#[command(name = "carbook-cli", about = "CLI de verificación y chaos testing para CARBOOK (P01-P10)")]
struct Cli {
    #[arg(long, default_value = "http://localhost:8080")]
    gateway_url: String,

    #[arg(long, default_value = "amqp://carbook_mq:CHANGE_ME_MQ@localhost:5672/%2f")]
    amqp_url: String,

    #[arg(long, default_value = "carpool.events")]
    exchange: String,

    #[command(subcommand)]
    command: Commands,
}

#[derive(Subcommand, Debug, PartialEq)]
enum Commands {
    /// Ejecuta P01 (flujo exitoso completo con student-ana)
    RunHappyPath,
    /// Ejecuta P07 (saldo insuficiente con student-luis -> CANCELLED_COMPENSATED)
    RunCompensation,
    /// Ejecuta P04 (inyecta dos veces el mismo SeatReserved con idéntico eventId)
    InjectDuplicate {
        #[arg(long, default_value = "student-ana")]
        passenger_id: String,
        #[arg(long, default_value_t = 100)]
        amount_cents: i64,
        #[arg(long)]
        event_id: Option<Uuid>,
    },
    /// Ejecuta P06 (envía un mensaje inválido o con simulatePermanentError a la cola)
    InjectDlq {
        #[arg(long)]
        malformed: bool,
    },
    /// Ejecuta P09 (verifica EvaluateDropoffProximity con grpcurl dentro y fuera de rango)
    CheckGrpc {
        #[arg(long, default_value = "localhost:9090")]
        target: String,
    },
}

fn build_seat_reserved_envelope(
    event_id: Uuid,
    correlation_id: Uuid,
    request_id: Uuid,
    route_id: Uuid,
    passenger_id: &str,
    amount_cents: i64,
    simulate_permanent_error: bool,
) -> Value {
    json!({
        "eventId": event_id.to_string(),
        "eventType": "SeatReserved",
        "occurredAt": Utc::now().to_rfc3339(),
        "correlationId": correlation_id.to_string(),
        "traceparent": Value::Null,
        "payload": {
            "requestId": request_id.to_string(),
            "routeId": route_id.to_string(),
            "passengerId": passenger_id,
            "dropoffLat": -0.1815,
            "dropoffLng": -78.484863,
            "amountCents": amount_cents,
            "simulateTransientError": false,
            "simulatePermanentError": simulate_permanent_error
        }
    })
}

async fn create_sample_route(client: &Client, gateway: &str) -> Result<Uuid, String> {
    let body = json!({
        "driverId": "driver-mateo",
        "driverName": "Mateo",
        "vehicleLabel": "Kia Picanto Gris",
        "originName": "Campus Central",
        "destinationName": "Parque La Carolina",
        "waypoints": [
            { "name": "Av. Patria", "lat": -0.198, "lng": -78.498 },
            { "name": "Parque La Carolina", "lat": -0.180653, "lng": -78.484863 }
        ],
        "endLat": -0.180653,
        "endLng": -78.484863,
        "maxDetourMeters": 500,
        "contributionCents": 100,
        "totalSeats": 3,
        "departureTime": "17:30"
    });

    let res = client
        .post(format!("{gateway}/api/v1/routes"))
        .json(&body)
        .send()
        .await
        .map_err(|e| format!("POST /routes failed: {e}"))?;

    let status = res.status();
    let json: Value = res.json().await.map_err(|e| format!("parse route JSON: {e}"))?;
    if !status.is_success() {
        return Err(format!("POST /routes returned {status}: {json}"));
    }
    let id_str = json["id"]
        .as_str()
        .ok_or_else(|| format!("missing route id in {json}"))?;
    Uuid::parse_str(id_str).map_err(|e| format!("invalid route UUID: {e}"))
}

async fn run_saga_flow(
    client: &Client,
    gateway: &str,
    passenger_id: &str,
    expected_status: &str,
    label: &str,
) -> Result<(), String> {
    let route_id = create_sample_route(client, gateway).await?;
    let req_body = json!({
        "routeId": route_id.to_string(),
        "passengerId": passenger_id,
        "dropoffLat": -0.1815,
        "dropoffLng": -78.484863,
        "simulateTransientError": false,
        "simulatePermanentError": false
    });

    let res = client
        .post(format!("{gateway}/api/v1/ride-requests"))
        .json(&req_body)
        .send()
        .await
        .map_err(|e| format!("POST /ride-requests failed: {e}"))?;

    let status = res.status();
    let created: Value = res.json().await.map_err(|e| format!("parse response: {e}"))?;
    if !status.is_success() {
        return Err(format!("POST /ride-requests returned {status}: {created}"));
    }

    let request_id = created["requestId"]
        .as_str()
        .ok_or("missing requestId")?
        .to_string();
    let correlation_id = created["correlationId"].as_str().unwrap_or("-");

    let mut final_state = String::new();
    for _ in 0..20 {
        tokio::time::sleep(Duration::from_millis(500)).await;
        let poll: Value = client
            .get(format!("{gateway}/api/v1/ride-requests/{request_id}"))
            .send()
            .await
            .map_err(|e| format!("GET /ride-requests/{request_id} failed: {e}"))?
            .json()
            .await
            .map_err(|e| format!("parse poll JSON: {e}"))?;
        final_state = poll["status"].as_str().unwrap_or("").to_string();
        if final_state == "CONFIRMED"
            || final_state == "CANCELLED_COMPENSATED"
            || final_state == "FAILED_VALIDATION"
        {
            break;
        }
    }

    println!("| Prueba | Route ID | Request ID | Correlation ID | Estado final |");
    println!("| :--- | :--- | :--- | :--- | :--- |");
    println!("| {label} | `{route_id}` | `{request_id}` | `{correlation_id}` | `{final_state}` |");

    if final_state != expected_status {
        return Err(format!("expected {expected_status}, got {final_state}"));
    }
    Ok(())
}

async fn publish_amqp(amqp_url: &str, exchange: &str, routing_key: &str, payload: &[u8]) -> Result<(), String> {
    let conn = Connection::connect(amqp_url, ConnectionProperties::default())
        .await
        .map_err(|e| format!("AMQP connect failed: {e}"))?;
    let ch = conn
        .create_channel()
        .await
        .map_err(|e| format!("AMQP channel failed: {e}"))?;

    ch.basic_publish(
        exchange,
        routing_key,
        BasicPublishOptions::default(),
        payload,
        BasicProperties::default()
            .with_content_type("application/json".into())
            .with_delivery_mode(2),
    )
    .await
    .map_err(|e| format!("AMQP publish failed: {e}"))?
    .await
    .map_err(|e| format!("AMQP confirm failed: {e}"))?;

    Ok(())
}

fn run_grpcurl(target: &str, dropoff_lat: f64) -> Result<String, String> {
    let payload = json!({
        "correlation_id": Uuid::new_v4().to_string(),
        "route_id": Uuid::new_v4().to_string(),
        "route_end_lat": -0.180653,
        "route_end_lng": -78.484863,
        "dropoff_lat": dropoff_lat,
        "dropoff_lng": -78.484863,
        "max_detour_meters": 500
    })
    .to_string();

    let output = Command::new("grpcurl")
        .args([
            "-plaintext",
            "-d",
            &payload,
            target,
            "routematcher.v1.RouteMatcherService/EvaluateDropoffProximity",
        ])
        .output()
        .map_err(|e| format!("failed to execute grpcurl: {e}"))?;

    if !output.status.success() {
        return Err(String::from_utf8_lossy(&output.stderr).to_string());
    }
    Ok(String::from_utf8_lossy(&output.stdout).to_string())
}

#[tokio::main]
async fn main() {
    let cli = Cli::parse();
    let client = Client::new();

    let result: Result<(), String> = match cli.command {
        Commands::RunHappyPath => {
            run_saga_flow(&client, &cli.gateway_url, "student-ana", "CONFIRMED", "P01").await
        }
        Commands::RunCompensation => {
            run_saga_flow(
                &client,
                &cli.gateway_url,
                "student-luis",
                "CANCELLED_COMPENSATED",
                "P07",
            )
            .await
        }
        Commands::InjectDuplicate {
            passenger_id,
            amount_cents,
            event_id,
        } => {
            let ev_id = event_id.unwrap_or_else(Uuid::new_v4);
            let corr_id = Uuid::new_v4();
            let req_id = Uuid::new_v4();
            let route_id = Uuid::new_v4();
            let env = build_seat_reserved_envelope(
                ev_id,
                corr_id,
                req_id,
                route_id,
                &passenger_id,
                amount_cents,
                false,
            );
            let bytes = serde_json::to_vec(&env).unwrap();
            match publish_amqp(&cli.amqp_url, &cli.exchange, "ride.seat.reserved", &bytes).await {
                Ok(()) => {
                    match publish_amqp(&cli.amqp_url, &cli.exchange, "ride.seat.reserved", &bytes).await {
                        Ok(()) => {
                            println!("P04 · Publicado SeatReserved duplicado x2 con eventId={ev_id}, correlationId={corr_id}");
                            Ok(())
                        }
                        Err(e) => Err(e),
                    }
                }
                Err(e) => Err(e),
            }
        }
        Commands::InjectDlq { malformed } => {
            let bytes = if malformed {
                b"{invalid-json".to_vec()
            } else {
                let env = build_seat_reserved_envelope(
                    Uuid::new_v4(),
                    Uuid::new_v4(),
                    Uuid::new_v4(),
                    Uuid::new_v4(),
                    "student-ana",
                    100,
                    true,
                );
                serde_json::to_vec(&env).unwrap()
            };
            publish_amqp(&cli.amqp_url, &cli.exchange, "ride.seat.reserved", &bytes)
                .await
                .map(|_| println!("P06 · Mensaje permanente enviado a {}", cli.exchange))
        }
        Commands::CheckGrpc { target } => {
            let ok_out = run_grpcurl(&target, -0.1815);
            let far_out = run_grpcurl(&target, -0.230653);
            match (ok_out, far_out) {
                (Ok(a), Ok(b)) => {
                    println!("P09 · Dentro de rango:\n{a}\nP09 · Fuera de rango:\n{b}");
                    Ok(())
                }
                (Err(e), _) | (_, Err(e)) => Err(e),
            }
        }
    };

    if let Err(err) = result {
        eprintln!("ERROR: {err}");
        std::process::exit(1);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cli_parses_all_subcommands() {
        let c1 = Cli::try_parse_from(["carbook-cli", "run-happy-path"]).unwrap();
        assert_eq!(c1.command, Commands::RunHappyPath);

        let c2 = Cli::try_parse_from(["carbook-cli", "run-compensation"]).unwrap();
        assert_eq!(c2.command, Commands::RunCompensation);

        let c3 = Cli::try_parse_from([
            "carbook-cli",
            "inject-duplicate",
            "--passenger-id",
            "student-ana",
            "--amount-cents",
            "100",
        ])
        .unwrap();
        assert!(matches!(c3.command, Commands::InjectDuplicate { .. }));

        let c4 = Cli::try_parse_from(["carbook-cli", "inject-dlq", "--malformed"]).unwrap();
        assert_eq!(c4.command, Commands::InjectDlq { malformed: true });

        let c5 = Cli::try_parse_from(["carbook-cli", "check-grpc"]).unwrap();
        assert_eq!(
            c5.command,
            Commands::CheckGrpc {
                target: "localhost:9090".to_string()
            }
        );
    }

    #[test]
    fn envelope_has_required_fields() {
        let ev = Uuid::new_v4();
        let corr = Uuid::new_v4();
        let req = Uuid::new_v4();
        let route = Uuid::new_v4();
        let env = build_seat_reserved_envelope(ev, corr, req, route, "student-ana", 100, true);
        assert_eq!(env["eventType"], "SeatReserved");
        assert_eq!(env["eventId"], ev.to_string());
        assert_eq!(env["correlationId"], corr.to_string());
        assert_eq!(env["payload"]["simulatePermanentError"], true);
    }
}
