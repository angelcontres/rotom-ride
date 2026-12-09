import { httpClient } from "../../../shared/api/httpClient";
import type { AuditEvent, SagaTimeline } from "../../../shared/api/types";

/** GET /api/v1/audit/sagas/{correlationId}: línea de tiempo persistida (fallback al SSE). */
export function getSagaTimeline(correlationId: string): Promise<SagaTimeline> {
  return httpClient.get<SagaTimeline>(
    `/api/v1/audit/sagas/${encodeURIComponent(correlationId)}`,
  );
}

export type SseConnectionState = "connecting" | "open" | "closed" | "error";

/**
 * Suscripción SSE a /api/v1/audit/stream vía Nginx -> api-gateway -> audit-stream-service.
 * El backend emite cada evento con su eventType como nombre de evento SSE y el
 * AuditEvent serializado como data. Devuelve la función para cerrar.
 */
export function subscribeAuditStream(
  onEvent: (event: AuditEvent) => void,
  onState: (state: SseConnectionState) => void,
): () => void {
  const source = new EventSource("/api/v1/audit/stream");
  onState("connecting");

  const knownTypes = [
    "SeatReserved",
    "ContributionApproved",
    "ContributionRejected",
    "RideConfirmed",
    "RideCancelled",
  ];
  const listener = (message: MessageEvent<string>) => {
    try {
      onEvent(JSON.parse(message.data) as AuditEvent);
    } catch {
      // Evento no-JSON (p. ej. keep-alive): se ignora en la UI.
    }
  };

  for (const type of knownTypes) source.addEventListener(type, listener as EventListener);
  source.onopen = () => onState("open");
  source.onerror = () => onState(source.readyState === EventSource.CLOSED ? "closed" : "error");

  return () => {
    for (const type of knownTypes) source.removeEventListener(type, listener as EventListener);
    source.close();
    onState("closed");
  };
}
