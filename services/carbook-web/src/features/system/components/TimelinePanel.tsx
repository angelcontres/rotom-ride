import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError } from "../../../shared/api/httpClient";
import type { AuditEvent } from "../../../shared/api/types";
import { formatDateTime, shortId } from "../../../shared/utils/formatters";
import { getSagaTimeline } from "../services/auditService";
import styles from "./TimelinePanel.module.css";

interface TimelinePanelProps {
  correlationId: string;
  onCorrelationChange: (correlationId: string) => void;
  /** Incrementar para forzar la carga (clic en el feed, reconexión SSE, etc.). */
  reloadTick: number;
}

/** Historial REST del audit-stream-service para una Saga (fallback/reconciliación del SSE). */
export function TimelinePanel({ correlationId, onCorrelationChange, reloadTick }: TimelinePanelProps) {
  const [timeline, setTimeline] = useState<AuditEvent[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const firstTickRef = useRef(true);

  const load = useCallback(async (id: string) => {
    if (!id.trim()) return;
    try {
      const result = await getSagaTimeline(id.trim());
      setTimeline(result.events);
      setError(null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "No se pudo cargar la línea de tiempo.");
    }
  }, []);

  useEffect(() => {
    if (firstTickRef.current) {
      firstTickRef.current = false;
      return;
    }
    void load(correlationId);
    // Solo reacciona a reloadTick; el input se lee al momento de cargar.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [reloadTick]);

  return (
    <section className={styles.panel} aria-label="Línea de tiempo por correlationId">
      <h2 className={styles.panelTitle}>Línea de tiempo por correlationId</h2>
      <div className={styles.lookupRow}>
        <input
          className={styles.lookupInput}
          aria-label="correlationId de la saga"
          placeholder="UUID de correlación…"
          value={correlationId}
          onChange={(e) => onCorrelationChange(e.target.value)}
          onKeyDown={(e) => e.key === "Enter" && void load(correlationId)}
        />
        <button
          type="button"
          className={styles.ghostBtn}
          disabled={!correlationId.trim()}
          onClick={() => void load(correlationId)}
        >
          Cargar historial
        </button>
      </div>
      {error ? (
        <div className={styles.banner} role="alert">
          {error}
        </div>
      ) : null}
      {timeline === null ? (
        <p className={styles.note}>
          Historial REST del audit-stream-service (fallback y reconciliación al reconectar el
          SSE). Clic en un evento en vivo para cargarlo aquí.
        </p>
      ) : timeline.length === 0 ? (
        <p className={styles.empty}>Sin eventos registrados para ese correlationId.</p>
      ) : (
        <ul className={styles.timeline}>
          {timeline.map((event) => (
            <li key={event.eventId} className={styles.timelineItem}>
              <span className={styles.eventType}>{event.eventType}</span>
              <span className={styles.feedMeta}>
                {event.routingKey} · {event.sourceService} · {formatDateTime(event.receivedAt)} ·
                event {shortId(event.eventId)}
                {event.retryCount ? ` · reintentos ${event.retryCount}` : ""}
                {event.xDeathCount ? ` · x-death ${event.xDeathCount}` : ""}
              </span>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
