use std::{convert::Infallible, future::Future, pin::Pin, sync::Arc};

use axum::{
    extract::{Path, State},
    http::StatusCode,
    response::{
        sse::{Event, KeepAlive, Sse},
        IntoResponse, Json,
    },
    routing::get,
    Router,
};
use futures_util::Stream;
use serde::Serialize;
use serde_json::json;
use sqlx::PgPool;
use tokio::sync::broadcast;
use tokio_stream::{wrappers::BroadcastStream, StreamExt as _};
use uuid::Uuid;

use crate::{db, model::AuditEvent};

pub type BoxFuture<'a, T> = Pin<Box<dyn Future<Output = T> + Send + 'a>>;

pub trait TimelineReader: Send + Sync {
    fn list_by_correlation(&self, correlation_id: Uuid) -> BoxFuture<'_, Result<Vec<AuditEvent>, String>>;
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
}

#[derive(Clone)]
pub struct AppState {
    pub reader: Arc<dyn TimelineReader>,
    pub tx: broadcast::Sender<AuditEvent>,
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

async fn stream_events(
    State(state): State<AppState>,
) -> Sse<impl Stream<Item = Result<Event, Infallible>>> {
    let rx = state.tx.subscribe();
    let stream = BroadcastStream::new(rx).filter_map(|item| match item {
        Ok(ev) => {
            let data = serde_json::to_string(&ev).unwrap_or_else(|_| "{}".to_string());
            Some(Ok(Event::default().event(ev.event_type).data(data)))
        }
        Err(_) => None,
    });

    Sse::new(stream).keep_alive(KeepAlive::default())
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
            }],
        });

        let app = build_router(AppState { reader, tx });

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
}
