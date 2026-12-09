import { useCallback, useEffect, useState } from "react";
import { Activity, RefreshCw } from "lucide-react";
import { ApiError } from "../../../shared/api/httpClient";
import type { MonitoringOverview } from "../../../shared/api/types";
import { formatDateTime } from "../../../shared/utils/formatters";
import { getMonitoringOverview } from "../services/monitoringService";
import styles from "./MonitoringPanel.module.css";

const AUTO_REFRESH_MS = 20000;

const SAGA_COUNT_FIELDS = [
  ["PENDING_VALIDATION", "pendingValidation"],
  ["SEAT_RESERVED", "seatReserved"],
  ["CONFIRMED", "confirmed"],
  ["FAILED_VALIDATION", "failedValidation"],
  ["CANCELLED_COMPENSATED", "cancelledCompensated"],
] as const;

/**
 * Panel de monitoreo real (CBK-27/P15): consume GET /api/v1/monitoring/overview
 * (salud/latencia Java·Python·Go·RabbitMQ·Rust, conteos de Sagas, colas y DLQ).
 * Si el endpoint falla muestra el error; jamás cifras simuladas.
 */
export function MonitoringPanel({ refreshTick }: { refreshTick: number }) {
  const [overview, setOverview] = useState<MonitoringOverview | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  const load = useCallback(async () => {
    try {
      setOverview(await getMonitoringOverview());
      setError(null);
    } catch (err) {
      setError(
        err instanceof ApiError
          ? `${err.message} (HTTP ${err.status}): el panel no muestra datos de ejemplo.`
          : "No se pudo cargar el monitoreo real.",
      );
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
    const timer = window.setInterval(() => void load(), AUTO_REFRESH_MS);
    return () => window.clearInterval(timer);
  }, [load, refreshTick]);

  const summary = overview?.sagaSummary ?? null;
  const countOf = (field: (typeof SAGA_COUNT_FIELDS)[number][1]): string => {
    if (!summary) return "—";
    return String(summary[field]);
  };

  return (
    <section className={styles.panel} aria-label="Panel de monitoreo real">
      <div className={styles.head}>
        <h2 className={styles.title}>
          <Activity size={14} strokeWidth={1.75} aria-hidden="true" /> Monitoreo real
        </h2>
        <button
          type="button"
          className={styles.ghostBtn}
          onClick={() => void load()}
          aria-label="Actualizar monitoreo"
        >
          <RefreshCw size={13} strokeWidth={1.75} aria-hidden="true" /> Actualizar
        </button>
      </div>

      {loading && !overview ? <p className={styles.empty}>Consultando estado real…</p> : null}
      {error ? (
        <div className={styles.banner} role="alert">
          {error}
        </div>
      ) : null}

      {overview ? (
        <>
          <p className={styles.note}>
            Actualizado {formatDateTime(overview.generatedAt)} vía gateway → audit-stream-service.
          </p>

          <ul className={styles.services}>
            {overview.services.map((service) => (
              <li key={service.name} className={styles.serviceRow}>
                <span
                  className={`${styles.dot} ${service.status === "UP" ? styles.dotUp : styles.dotDown}`}
                  aria-hidden="true"
                />
                <span className={styles.serviceName}>{service.name}</span>
                <span className={styles.serviceStatus}>{service.status}</span>
                <span className={`${styles.latency} tabular-nums`}>
                  {service.latencyMs === null ? "—" : `${service.latencyMs} ms`}
                </span>
              </li>
            ))}
          </ul>

          <h3 className={styles.subTitle}>Sagas por estado (rides-service)</h3>
          <ul className={styles.counts}>
            {SAGA_COUNT_FIELDS.map(([label, field]) => (
              <li key={field} className={styles.countItem}>
                <span className={styles.countLabel}>{label}</span>
                <span className={`${styles.countValue} tabular-nums`}>{countOf(field)}</span>
              </li>
            ))}
            <li className={styles.countItem}>
              <span className={styles.countLabel}>OUTBOX PENDING</span>
              <span className={`${styles.countValue} tabular-nums`}>
                {overview.outboxPending === null ? "—" : overview.outboxPending}
              </span>
            </li>
          </ul>

          <h3 className={styles.subTitle}>RabbitMQ (Management API)</h3>
          <p className={styles.note}>
            Listas <span className="tabular-nums">{overview.queuesReady}</span> · sin ack{" "}
            <span className="tabular-nums">{overview.queuesUnacknowledged}</span> · en DLQ{" "}
            <span className="tabular-nums">{overview.dlqMessages}</span>
          </p>
          {overview.queues.length === 0 ? (
            <p className={styles.empty}>Sin colas reportadas por el broker.</p>
          ) : (
            <ul className={styles.queues}>
              {overview.queues.map((queue) => (
                <li
                  key={queue.name}
                  className={`${styles.queueRow} ${queue.name.endsWith(".dlq") ? styles.queueDlq : ""}`}
                >
                  <span className={styles.queueName}>{queue.name}</span>
                  <span className={`${styles.queueMeta} tabular-nums`}>
                    ready {queue.messagesReady} · unacked {queue.messagesUnacknowledged} · total{" "}
                    {queue.messages}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </>
      ) : null}
    </section>
  );
}
