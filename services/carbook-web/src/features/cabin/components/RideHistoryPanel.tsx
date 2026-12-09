import { useMemo, useState } from "react";
import { History, RefreshCw } from "lucide-react";
import type { RideRequestResponse } from "../../../shared/api/types";
import { formatDateTime, formatMoney, shortId } from "../../../shared/utils/formatters";
import {
  SAGA_BUCKET_LABELS,
  SAGA_BUCKET_ORDER,
  SAGA_STATUS_LABELS,
  sagaBucketOf,
  type SagaBucket,
} from "../../../shared/utils/sagaStatus";
import styles from "./RideHistoryPanel.module.css";

type Filter = SagaBucket | "all";

interface RideHistoryPanelProps {
  items: RideRequestResponse[];
  loading: boolean;
  error: { message: string; status: number } | null;
  selectedRequestId: string | null;
  onRetry: () => void;
  onSelect: (item: RideRequestResponse) => void;
}

/**
 * Portal de usuario (CBK-27/P11): historial persistido con pendientes,
 * completadas, fallidas y compensadas diferenciadas visualmente. Clic en una
 * fila carga su Saga (requestId/correlationId) en el panel de estado.
 */
export function RideHistoryPanel({
  items,
  loading,
  error,
  selectedRequestId,
  onRetry,
  onSelect,
}: RideHistoryPanelProps) {
  const [filter, setFilter] = useState<Filter>("all");

  const counts = useMemo(() => {
    const result: Record<SagaBucket, number> = {
      pending: 0,
      completed: 0,
      failed: 0,
      compensated: 0,
    };
    for (const item of items) result[sagaBucketOf(item.status)] += 1;
    return result;
  }, [items]);

  const visible =
    filter === "all"
      ? items
      : items.filter((item) => sagaBucketOf(item.status) === filter);

  return (
    <section className={styles.panel} aria-label="Historial de solicitudes">
      <div className={styles.head}>
        <h2 className={styles.title}>
          <History size={14} strokeWidth={1.75} aria-hidden="true" /> Tu historial persistido
        </h2>
        <button type="button" className={styles.ghostBtn} onClick={onRetry} aria-label="Recargar historial">
          <RefreshCw size={13} strokeWidth={1.75} aria-hidden="true" /> Recargar
        </button>
      </div>
      <p className={styles.note}>
        Se recupera desde rides-service al recargar la app: el estado mostrado es el real, sin
        éxito prematuro antes de <b>CONFIRMED</b>.
      </p>

      <div className={styles.chips} role="group" aria-label="Filtrar historial por estado">
        <button
          type="button"
          className={filter === "all" ? styles.chipActive : styles.chip}
          aria-pressed={filter === "all"}
          onClick={() => setFilter("all")}
        >
          Todas <span className="tabular-nums">({items.length})</span>
        </button>
        {SAGA_BUCKET_ORDER.map((bucket) => (
          <button
            key={bucket}
            type="button"
            className={filter === bucket ? styles.chipActive : styles.chip}
            aria-pressed={filter === bucket}
            onClick={() => setFilter(bucket)}
          >
            {SAGA_BUCKET_LABELS[bucket]} <span className="tabular-nums">({counts[bucket]})</span>
          </button>
        ))}
      </div>

      {loading ? <p className={styles.empty}>Cargando tu historial…</p> : null}
      {!loading && error ? (
        <div className={styles.banner} role="alert">
          {error.status === 404
            ? "Historial no disponible: GET /api/v1/ride-requests aún no está desplegado (CBK-25). No se muestran datos de ejemplo."
            : error.message}{" "}
          <button type="button" className={styles.ghostBtn} onClick={onRetry}>
            Reintentar
          </button>
        </div>
      ) : null}
      {!loading && !error && visible.length === 0 ? (
        <p className={styles.empty}>
          {items.length === 0
            ? "Aún no pediste ningún cupo: tu primera solicitud aparecerá aquí."
            : "Sin solicitudes en este grupo."}
        </p>
      ) : null}

      <ul className={styles.list}>
        {visible.map((item) => {
          const bucket = sagaBucketOf(item.status);
          const selected = item.requestId === selectedRequestId;
          return (
            <li key={item.requestId}>
              <button
                type="button"
                className={`${styles.row} ${selected ? styles.rowSelected : ""}`}
                aria-pressed={selected}
                aria-label={`Ver solicitud ${shortId(item.requestId)}, estado ${SAGA_STATUS_LABELS[item.status]}`}
                onClick={() => onSelect(item)}
              >
                <span className={`${styles.badge} ${styles[`badge_${bucket}`]}`}>
                  {SAGA_STATUS_LABELS[item.status]}
                </span>
                <span className={styles.rowMain}>
                  <span className={styles.ids} title={`requestId ${item.requestId}`}>
                    req {shortId(item.requestId)} · corr {shortId(item.correlationId)}
                  </span>
                  <span className={styles.meta}>
                    {formatDateTime(item.createdAt)} · <span className="tabular-nums">{formatMoney(item.quotedAmountCents)}</span>
                    {item.failureReason ? ` · ${item.failureReason}` : ""}
                  </span>
                </span>
              </button>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
