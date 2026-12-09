use std::{
    convert::Infallible, future::Future, pin::Pin, sync::Arc, time::Duration,
};

use axum::{
    extract::{Path, Query, State},
    http::{HeaderMap, StatusCode},
    response::{
        sse::{Event, KeepAlive, Sse},
        IntoResponse, Json,
    },
    routing::get,
    Router,
};
use futures_util::Stream;
use serde::{Deserialize, Serialize};
use serde_json::json;
use sqlx::PgPool;
use tokio::sync::broadcast;
use tokio_stream::{wrappers::BroadcastStream, StreamExt as _};
use uuid::Uuid;

use crate::{config::Config, db, model::AuditEvent, monitoring};

pub type BoxFuture<'a, T> = Pin<Box<dyn Future<Output = T> + Send + 'a>>;

pub trait TimelineReader: Send + Sync {
    fn list_by_correlation(&self, correlation_id: Uuid) -> BoxFuture<'_, Result<Vec<AuditEvent>, String>>;
    /// Replay tras Last-Event-ID (CBK-26/P14); vacío si el id no existe.
    fn list_after_event(&self, last_event_id: Uuid) -> BoxFuture<'_, Result<Vec<AuditEvent>, String>>;
}

pub struct PgTimelineReader {
    pub pool: PgPool,
}

impl TimelineReader for PgTimelineReader {
    fn list_by_correlation(&self, correlation_id: Uuid) -> BoxFuture<'_, Result<Vec<AuditEvent>, String>> {
        Box::pin(async move {
            db::find_by_correlation_id(&self.pool, correlation_id)
                .await
                .map_err(|e| e.to_string())
        })
    }

    fn list_after_event(&self, last_event_id: Uuid) -> BoxFuture<'_, Result<Vec<AuditEvent>, String>> {
        Box::pin(async move {
            db::find_after_event(&self.pool, last_event_id, 256)
                .await
                .map_err(|e| e.to_string())
        })
    }
}

#[derive(Clone)]
pub struct AppState {
    pub reader: Arc<dyn TimelineReader>,
    pub tx: broadcast::Sender<AuditEvent>,
    pub cfg: Config,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct SagaTimelineResponse {
    correlation_id: Uuid,
    count: usize,
    events: Vec<AuditEvent>,
}

pub fn build_router(state: AppState) -> Router {
    Router::new()
        .route("/health", get(health))
        .route("/api/v1/audit/sagas/:correlation_id", get(get_saga_timeline))
        .route("/api/v1/audit/stream", get(stream_events))
        .route("/api/v1/monitoring/overview", get(get_monitoring_overview))
        .with_state(state)
}

async fn health() -> impl IntoResponse {
    Json(json!({ "status": "UP", "service": "audit-stream-service" }))
}

async fn get_saga_timeline(
    State(state): State<AppState>,
    Path(raw_id): Path<String>,
) -> impl IntoResponse {
    let correlation_id = match Uuid::parse_str(raw_id.trim()) {
        Ok(id) => id,
        Err(_) => {
            return (
                StatusCode::UNPROCESSABLE_ENTITY,
                Json(json!({
                    "message": "Datos de entrada inválidos",
                    "errors": { "correlationId": ["Debe ser un UUID válido"] }
                })),
            )
                .into_response();
        }
    };

    match state.reader.list_by_correlation(correlation_id).await {
        Ok(events) => (
            StatusCode::OK,
            Json(SagaTimelineResponse {
                correlation_id,
                count: events.len(),
                events,
            }),
        )
            .into_response(),
        Err(err) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "message": "Error consultando auditoría", "detail": err })),
        )
            .into_response(),
    }
}

async fn get_monitoring_overview(State(state): State<AppState>) -> impl IntoResponse {
    Json(monitoring::build_overview(&state.cfg).await)
}

#[derive(Deserialize)]
struct StreamQuery {
    #[serde(rename = "lastEventId")]
    last_event_id: Option<String>,
}

fn to_sse_event(ev: &AuditEvent) -> Event {
    let data = serde_json::to_string(ev).unwrap_or_else(|_| "{}".to_string());
    // id: habilita Last-Event-ID automático del navegador y replay manual (CBK-26).
    Event::default()
        .id(ev.event_id.to_string())
        .event(ev.event_type.clone())
        .data(data)
}

async fn stream_events(
    State(state): State<AppState>,
    headers: HeaderMap,
    Query(query): Query<StreamQuery>,
) -> Sse<impl Stream<Item = Result<Event, Infallible>>> {
    // Replay acotado de lo perdido durante la desconexión (P14): primero los
    // eventos persistidos tras el Last-Event-ID, luego el broadcast en vivo.
    let last_raw = headers
        .get("last-event-id")
        .and_then(|v| v.to_str().ok())
        .map(str::to_string)
        .or(query.last_event_id);
    let replay: Vec<AuditEvent> = match last_raw.and_then(|v| Uuid::parse_str(v.trim()).ok()) {
        Some(last_id) => state
            .reader
            .list_after_event(last_id)
            .await
            .unwrap_or_default(),
        None => Vec::new(),
    };
    let replay_stream = futures_util::stream::iter(
        replay.iter().map(to_sse_event).map(Ok).collect::<Vec<_>>(),
    );

    let rx = state.tx.subscribe();
    let live_stream = BroadcastStream::new(rx).filter_map(|item| match item {
        Ok(ev) => Some(Ok(to_sse_event(&ev))),
        Err(_) => None,
    });

    // Comentario inicial: fuerza el envío inmediato de cabeceras SSE (sin esto,
    // el primer byte sale recién con el primer evento o el keep-alive de 15 s
    // y el navegador queda en "connecting" aunque la ruta sea correcta).
    let initial = futures_util::stream::once(async { Ok(Event::default().comment("connected")) });
    let stream = initial.chain(replay_stream).chain(live_stream);
    Sse::new(stream).keep_alive(
        KeepAlive::new()
            .interval(Duration::from_secs(15))
            .text("keep-alive"),
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::{body::Body, http::Request};
    use chrono::Utc;
    use tower::ServiceExt;

    struct FakeReader {
        events: Vec<AuditEvent>,
    }

    impl TimelineReader for FakeReader {
        fn list_by_correlation(&self, correlation_id: Uuid) -> BoxFuture<'_, Result<Vec<AuditEvent>, String>> {
            let filtered: Vec<AuditEvent> = self
                .events
                .iter()
                .filter(|e| e.correlation_id == correlation_id)
                .cloned()
                .collect();
            Box::pin(async move { Ok(filtered) })
        }

        fn list_after_event(&self, _last_event_id: Uuid) -> BoxFuture<'_, Result<Vec<AuditEvent>, String>> {
            Box::pin(async move { Ok(Vec::new()) })
        }
    }

    #[tokio::test]
    async fn health_and_timeline_endpoints() {
        let corr_id = Uuid::new_v4();
        let (tx, _) = broadcast::channel(16);
        let reader = Arc::new(FakeReader {
            events: vec![AuditEvent {
                event_id: Uuid::new_v4(),
                correlation_id: corr_id,
                event_type: "SeatReserved".to_string(),
                routing_key: "ride.seat.reserved".to_string(),
                source_service: "rides-service".to_string(),
                payload: json!({"passengerId": "student-ana"}),
                occurred_at: Utc::now(),
                received_at: Utc::now(),
                retry_count: None,
                x_death_count: None,
            }],
        });

        let app = build_router(AppState {
            reader,
            tx,
            cfg: Config::from_env(),
        });

        let res_health = app
            .clone()
            .oneshot(Request::builder().uri("/health").body(Body::empty()).unwrap())
            .await
            .unwrap();
        assert_eq!(res_health.status(), StatusCode::OK);

        let res_bad = app
            .clone()
            .oneshot(
                Request::builder()
                    .uri("/api/v1/audit/sagas/not-a-uuid")
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(res_bad.status(), StatusCode::UNPROCESSABLE_ENTITY);

        let res_ok = app
            .oneshot(
                Request::builder()
                    .uri(format!("/api/v1/audit/sagas/{corr_id}"))
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(res_ok.status(), StatusCode::OK);
    }

    #[tokio::test]
    async fn monitoring_overview_route_exists() {
        let (tx, _) = broadcast::channel(16);
        let mut cfg = Config::from_env();
        cfg.rides_base_url = "http://127.0.0.1:1".to_string();
        cfg.contributions_base_url = "http://127.0.0.1:2".to_string();
        cfg.route_matcher_host = "127.0.0.1".to_string();
        cfg.route_matcher_port = 3;
        cfg.rabbitmq_management_base_url = "http://127.0.0.1:4".to_string();
        let reader = Arc::new(FakeReader { events: Vec::new() });
        let app = build_router(AppState { reader, tx, cfg });

        let res = app
            .oneshot(
                Request::builder()
                    .uri("/api/v1/monitoring/overview")
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::OK);
    }
}
