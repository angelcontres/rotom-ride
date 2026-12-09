import { useState } from "react";
import { getRideRequest } from "../../../shared/api/rideRequests";
import { ApiError } from "../../../shared/api/httpClient";
import { StatusStepper } from "../../../shared/components/StatusStepper";
import type { RideRequestResponse } from "../../../shared/api/types";
import { formatDistance, formatMoney, shortId } from "../../../shared/utils/formatters";
import styles from "./SagaLookupPanel.module.css";

/** Consulta GET /api/v1/ride-requests/{id}: estado persistido real de la Saga. */
export function SagaLookupPanel({
  onUseCorrelation,
}: {
  onUseCorrelation: (correlationId: string) => void;
}) {
  const [input, setInput] = useState("");
  const [saga, setSaga] = useState<RideRequestResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const lookup = async () => {
    const id = input.trim();
    if (!id) return;
    setBusy(true);
    setError(null);
    try {
      setSaga(await getRideRequest(id));
    } catch (err) {
      setSaga(null);
      setError(err instanceof ApiError ? err.message : "No se pudo consultar la Saga.");
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className={styles.panel} aria-label="Consultar estado de la Saga">
      <h2 className={styles.panelTitle}>Estado de la Saga por requestId</h2>
      <div className={styles.lookupRow}>
        <input
          className={styles.lookupInput}
          aria-label="requestId de la solicitud"
          placeholder="UUID de la solicitud…"
          value={input}
          onChange={(e) => setInput(e.target.value)}
          onKeyDown={(e) => e.key === "Enter" && void lookup()}
        />
        <button
          type="button"
          className={styles.ghostBtn}
          disabled={busy || !input.trim()}
          onClick={() => void lookup()}
        >
          Consultar
        </button>
      </div>
      {error ? (
        <div className={styles.banner} role="alert">
          {error}
        </div>
      ) : null}
      {saga ? (
        <>
          <StatusStepper status={saga.status} failureReason={saga.failureReason} />
          <span className={styles.feedMeta}>
            requestId {shortId(saga.requestId)} · correlationId {shortId(saga.correlationId)}
            <br />
            distancia {formatDistance(saga.distanceMeters)} · cotización{" "}
            {formatMoney(saga.quotedAmountCents)} · pasajero {saga.passengerId}
          </span>
          <button
            type="button"
            className={styles.ghostBtn}
            onClick={() => onUseCorrelation(saga.correlationId)}
          >
            Ver su línea de tiempo
          </button>
        </>
      ) : (
        <p className={styles.note}>
          Pega el requestId que la Cabina muestra tras pedir un cupo (o el de un 202 de
          curl/Postman) para ver el estado persistido en rides-service.
        </p>
      )}
    </section>
  );
}
