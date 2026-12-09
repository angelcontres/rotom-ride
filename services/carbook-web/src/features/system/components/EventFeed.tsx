import type { AuditEvent } from "../../../shared/api/types";
import { formatDateTime, shortId } from "../../../shared/utils/formatters";
import type { SseConnectionState } from "../services/auditService";
import styles from "./EventFeed.module.css";

const CONN_LABEL: Record<SseConnectionState, string> = {
  connecting: "Conectando a /api/v1/audit/stream…",
  open: "SSE en vivo (audit-stream-service vía gateway)",
  reconnecting: "SSE desconectado: reconectando con backoff y resincronizando por REST…",
  closed: "SSE cerrado",
  error: "SSE con error de red; reintentando con backoff…",
};

interface EventFeedProps {
  feed: AuditEvent[];
  conn: SseConnectionState;
  connected: boolean;
  onToggleConnection: () => void;
  onSelectEvent: (correlationId: string) => void;
}

/** Feed en vivo del stream SSE de auditoría; clic en un evento carga su línea de tiempo. */
export function EventFeed({ feed, conn, connected, onToggleConnection, onSelectEvent }: EventFeedProps) {
  const dotClass = conn === "open" ? styles.dotOpen : conn === "closed" ? styles.dotClosed : "";

  return (
    <section className={styles.panel} aria-label="Eventos en vivo por SSE">
      <h2 className={styles.panelTitle}>
        <span className={`${styles.dot} ${dotClass}`} aria-hidden="true" />
        Eventos en vivo · SSE
      </h2>
      <div className={styles.connLine}>
        <span aria-live="polite">{CONN_LABEL[conn]}</span>
        <button type="button" className={styles.ghostBtn} onClick={onToggleConnection}>
          {connected ? "Desconectar" : "Conectar stream"}
        </button>
      </div>
      {feed.length === 0 ? (
        <p className={styles.empty}>
          Sin eventos todavía. Publica una ruta o pide un cupo en la Cabina: SeatReserved,
          ContributionApproved/Rejected y RideConfirmed/Cancelled aparecerán aquí al instante.
        </p>
      ) : (
        <ul className={styles.feed}>
          {feed.map((event) => (
            <li key={event.eventId}>
              <button
                type="button"
                className={styles.feedItem}
                aria-label={`Ver línea de tiempo de la saga ${shortId(event.correlationId)}`}
                onClick={() => onSelectEvent(event.correlationId)}
              >
                <span className={styles.eventType}>{event.eventType}</span>
                <span className={styles.feedMeta}>
                  {event.routingKey} · {event.sourceService} · {formatDateTime(event.occurredAt)} ·
                  corr {shortId(event.correlationId)}
                  {event.retryCount ? ` · reintentos ${event.retryCount}` : ""}
                  {event.xDeathCount ? ` · x-death ${event.xDeathCount}` : ""}
                </span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
