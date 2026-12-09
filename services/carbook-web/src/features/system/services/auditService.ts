import { httpClient } from "../../../shared/api/httpClient";
import type { SagaTimeline } from "../../../shared/api/types";

/** GET /api/v1/audit/sagas/{correlationId}: línea de tiempo persistida (fallback al SSE). */
export function getSagaTimeline(correlationId: string): Promise<SagaTimeline> {
  return httpClient.get<SagaTimeline>(
    `/api/v1/audit/sagas/${encodeURIComponent(correlationId)}`,
  );
}

/**
 * Estado visible de la conexión SSE. La suscripción propiamente tal vive en
 * shared/hooks/useResilientSse (backoff + Last-Event-ID, CBK-27/P14); aquí
 * solo queda el vocabulario que pinta EventFeed.
 */
export type SseConnectionState = "connecting" | "open" | "reconnecting" | "closed" | "error";
