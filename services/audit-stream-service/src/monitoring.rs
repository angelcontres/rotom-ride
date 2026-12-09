//! CBK-26: agregación en vivo para GET /api/v1/monitoring/overview.
//! Cero datos simulados: salud real de Java/Python/Go/RabbitMQ/Rust, conteos
//! reales de Sagas (HTTP a rides-service, ADR-004) y colas/DLQ reales desde
//! la RabbitMQ Management HTTP API.

use std::time::{Duration, Instant};

use chrono::{DateTime, Utc};
use serde::Serialize;
use serde_json::Value;
use tokio::{
    io::{AsyncReadExt, AsyncWriteExt},
    net::TcpStream,
    time::timeout,
};

use crate::config::Config;

const PROBE_TIMEOUT: Duration = Duration::from_millis(1500);

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ServiceHealth {
    pub name: String,
    pub status: String,
    pub latency_ms: Option<u128>,
}

#[derive(Serialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct QueueStat {
    pub name: String,
    pub messages_ready: i64,
    pub messages_unacknowledged: i64,
    pub messages: i64,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct OverviewResponse {
    pub generated_at: DateTime<Utc>,
    pub services: Vec<ServiceHealth>,
    /// Value crudo de GET /api/v1/ride-requests/summary (rides-service), o null si está caído.
    pub saga_summary: Option<Value>,
    pub outbox_pending: Option<i64>,
    pub queues_ready: i64,
    pub queues_unacknowledged: i64,
    pub dlq_messages: i64,
    pub queues: Vec<QueueStat>,
}

pub async fn build_overview(cfg: &Config) -> OverviewResponse {
    let rides_health = http_probe(
        "rides-service",
        &cfg.rides_base_url,
        "/actuator/health",
        None,
    )
    .await;
    let contributions_health = http_probe(
        "contributions-service",
        &cfg.contributions_base_url,
        "/api/v1/health",
        None,
    )
    .await;
    let route_matcher_health = tcp_probe(
        "route-matcher-service",
        &cfg.route_matcher_host,
        cfg.route_matcher_port,
    )
    .await;

    let basic = basic_auth(&cfg.rabbitmq_user, &cfg.rabbitmq_password);
    let rabbit_health = http_probe(
        "rabbitmq",
        &cfg.rabbitmq_management_base_url,
        "/api/overview",
        Some(&basic),
    )
    .await;

    let audit_health = ServiceHealth {
        name: "audit-stream-service".to_string(),
        status: "UP".to_string(),
        latency_ms: Some(0),
    };

    let saga_summary = http_get_json(
        &cfg.rides_base_url,
        "/api/v1/ride-requests/summary",
        None,
    )
    .await
    .ok();
    let outbox_pending = saga_summary
        .as_ref()
        .and_then(|v| v.get("outboxPending"))
        .and_then(Value::as_i64);

    let queues = load_queues(cfg, &basic).await;
    let queues_ready: i64 = queues.iter().map(|q| q.messages_ready).sum();
    let queues_unacknowledged: i64 = queues.iter().map(|q| q.messages_unacknowledged).sum();
    let dlq_messages: i64 = queues
        .iter()
        .filter(|q| q.name.ends_with(".dlq"))
        .map(|q| q.messages)
        .sum();

    OverviewResponse {
        generated_at: Utc::now(),
        services: vec![
            rides_health.is_up().health("rides-service"),
            contributions_health.is_up().health("contributions-service"),
            route_matcher_health.health("route-matcher-service"),
            rabbit_health.is_up().health("rabbitmq"),
            audit_health,
        ],
        saga_summary,
        outbox_pending,
        queues_ready,
        queues_unacknowledged,
        dlq_messages,
        queues,
    }
}

async fn load_queues(cfg: &Config, basic: &str) -> Vec<QueueStat> {
    let Some(value) = http_get_json(
        &cfg.rabbitmq_management_base_url,
        "/api/queues/%2F",
        Some(basic),
    )
    .await
    .ok()
    else {
        return Vec::new();
    };
    let Some(items) = value.as_array() else {
        return Vec::new();
    };
    let mut queues: Vec<QueueStat> = items
        .iter()
        .map(|item| QueueStat {
            name: item
                .get("name")
                .and_then(Value::as_str)
                .unwrap_or_default()
                .to_string(),
            messages_ready: item.get("messages_ready").and_then(Value::as_i64).unwrap_or(0),
            messages_unacknowledged: item
                .get("messages_unacknowledged")
                .and_then(Value::as_i64)
                .unwrap_or(0),
            messages: item.get("messages").and_then(Value::as_i64).unwrap_or(0),
        })
        .collect();
    queues.sort_by(|a, b| a.name.cmp(&b.name));
    queues
}

struct ProbeOutcome {
    up: bool,
    latency_ms: Option<u128>,
}

impl ProbeOutcome {
    fn is_up(self) -> Self {
        self
    }
    fn health(self, name: &str) -> ServiceHealth {
        ServiceHealth {
            name: name.to_string(),
            status: if self.up { "UP" } else { "DOWN" }.to_string(),
            latency_ms: self.latency_ms,
        }
    }
}

async fn http_probe(
    _name: &str,
    base_url: &str,
    path: &str,
    basic_auth: Option<&str>,
) -> ProbeOutcome {
    let started = Instant::now();
    match http_get_json(base_url, path, basic_auth).await {
        Ok(_) => ProbeOutcome {
            up: true,
            latency_ms: Some(started.elapsed().as_millis()),
        },
        Err(_) => ProbeOutcome {
            up: false,
            latency_ms: None,
        },
    }
}

async fn tcp_probe(name: &str, host: &str, port: u16) -> ProbeOutcome {
    let started = Instant::now();
    let addr = format!("{host}:{port}");
    let _ = name;
    match timeout(PROBE_TIMEOUT, TcpStream::connect(&addr)).await {
        Ok(Ok(_stream)) => ProbeOutcome {
            up: true,
            latency_ms: Some(started.elapsed().as_millis()),
        },
        _ => ProbeOutcome {
            up: false,
            latency_ms: None,
        },
    }
}

/// GET HTTP/1.1 mínimo sobre tokio (sin reqwest): soporta Content-Length y chunked.
pub async fn http_get_json(
    base_url: &str,
    path: &str,
    basic_auth: Option<&str>,
) -> Result<Value, String> {
    let (host, port) = parse_host_port(base_url)?;
    let mut stream = timeout(
        PROBE_TIMEOUT,
        TcpStream::connect(format!("{host}:{port}")),
    )
    .await
    .map_err(|_| "connect timeout".to_string())?
    .map_err(|e| e.to_string())?;

    let mut request = format!(
        "GET {path} HTTP/1.1\r\nHost: {host}:{port}\r\nAccept: application/json\r\nConnection: close\r\n"
    );
    if let Some(auth) = basic_auth {
        request.push_str(&format!("Authorization: Basic {auth}\r\n"));
    }
    request.push_str("\r\n");
    timeout(PROBE_TIMEOUT, stream.write_all(request.as_bytes()))
        .await
        .map_err(|_| "write timeout".to_string())?
        .map_err(|e| e.to_string())?;

    let mut raw = Vec::new();
    timeout(PROBE_TIMEOUT, stream.read_to_end(&mut raw))
        .await
        .map_err(|_| "read timeout".to_string())?
        .map_err(|e| e.to_string())?;

    let text = String::from_utf8_lossy(&raw);
    let mut split = text.splitn(2, "\r\n\r\n");
    let head = split.next().unwrap_or_default();
    let body = split.next().unwrap_or_default();
    let status: u16 = head
        .split_whitespace()
        .nth(1)
        .and_then(|v| v.parse().ok())
        .unwrap_or(0);
    if !(200..300).contains(&status) {
        return Err(format!("HTTP {status}"));
    }
    let decoded = if head.to_ascii_lowercase().contains("transfer-encoding: chunked") {
        decode_chunked(body)
    } else {
        body.to_string()
    };
    serde_json::from_str(&decoded).map_err(|e| e.to_string())
}

fn parse_host_port(base_url: &str) -> Result<(String, u16), String> {
    let rest = base_url
        .strip_prefix("http://")
        .ok_or_else(|| "solo http:// soportado".to_string())?;
    let authority = rest.split('/').next().unwrap_or_default();
    let (host, port) = authority
        .rsplit_once(':')
        .ok_or_else(|| "base_url sin puerto".to_string())?;
    let port: u16 = port.parse().map_err(|_| "puerto inválido".to_string())?;
    Ok((host.to_string(), port))
}

fn decode_chunked(body: &str) -> String {
    let mut out = String::new();
    let mut rest = body;
    loop {
        let Some(line_end) = rest.find("\r\n") else { break };
        let size = usize::from_str_radix(rest[..line_end].trim(), 16).unwrap_or(0);
        if size == 0 {
            break;
        }
        let start = line_end + 2;
        let end = (start + size).min(rest.len());
        out.push_str(&rest[start..end]);
        rest = &rest[end..].trim_start_matches("\r\n");
        if rest.is_empty() {
            break;
        }
    }
    out
}

fn basic_auth(user: &str, password: &str) -> String {
    base64_encode(format!("{user}:{password}").as_bytes())
}

fn base64_encode(input: &[u8]) -> String {
    const TABLE: &[u8] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::new();
    for chunk in input.chunks(3) {
        let b = [
            u32::from(chunk[0]),
            u32::from(*chunk.get(1).unwrap_or(&0)),
            u32::from(*chunk.get(2).unwrap_or(&0)),
        ];
        let n = (b[0] << 16) | (b[1] << 8) | b[2];
        out.push(TABLE[(n >> 18) as usize & 63] as char);
        out.push(TABLE[(n >> 12) as usize & 63] as char);
        out.push(if chunk.len() > 1 {
            TABLE[(n >> 6) as usize & 63] as char
        } else {
            '='
        });
        out.push(if chunk.len() > 2 {
            TABLE[n as usize & 63] as char
        } else {
            '='
        });
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn base64_matches_known_vector() {
        assert_eq!(base64_encode(b"carbook_mq:secret"), "Y2FyYm9va19tcTpzZWNyZXQ=");
        assert_eq!(basic_auth("a", "b"), "YTpi");
    }

    #[test]
    fn chunked_decoding_joins_chunks() {
        let raw = "4\r\nWiki\r\n5\r\npedia\r\n0\r\n\r\n";
        assert_eq!(decode_chunked(raw), "Wikipedia");
    }

    #[test]
    fn host_port_parsing() {
        assert_eq!(
            parse_host_port("http://rides-service:8081").unwrap(),
            ("rides-service".to_string(), 8081)
        );
        assert!(parse_host_port("https://x:443").is_err());
    }

    #[tokio::test]
    async fn overview_reports_down_without_panicking_when_backends_absent() {
        let mut cfg = Config::from_env();
        cfg.rides_base_url = "http://127.0.0.1:1".to_string();
        cfg.contributions_base_url = "http://127.0.0.1:2".to_string();
        cfg.route_matcher_host = "127.0.0.1".to_string();
        cfg.route_matcher_port = 3;
        cfg.rabbitmq_management_base_url = "http://127.0.0.1:4".to_string();

        let overview = build_overview(&cfg).await;
        assert_eq!(overview.services.len(), 5);
        assert!(overview.services.iter().take(4).all(|s| s.status == "DOWN"));
        assert_eq!(overview.services[4].status, "UP");
        assert!(overview.saga_summary.is_none());
        assert!(overview.queues.is_empty());
        assert_eq!(overview.dlq_messages, 0);
    }
}
