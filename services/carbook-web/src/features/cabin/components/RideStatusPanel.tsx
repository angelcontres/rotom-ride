import { StatusStepper } from "../../../shared/components/StatusStepper";
import type { RideRequestResponse } from "../../../shared/api/types";
import { formatDistance, formatMoney, shortId } from "../../../shared/utils/formatters";
import styles from "./RideStatusPanel.module.css";

interface RideStatusPanelProps {
  saga: RideRequestResponse;
  polling: boolean;
  pollError: string | null;
}

/** Estado en vivo de la Saga tras pedir cupo: stepper + IDs + distancia/cotización del servidor. */
export function RideStatusPanel({ saga, polling, pollError }: RideStatusPanelProps) {
  return (
    <section className={styles.panel} aria-label="Estado de la solicitud">
      <h2 className={styles.title}>Saga de tu solicitud</h2>
      <StatusStepper status={saga.status} failureReason={saga.failureReason} />
      <div className={styles.ids}>
        <span>
          requestId: <b>{shortId(saga.requestId)}</b> · correlationId:{" "}
          <b>{shortId(saga.correlationId)}</b>
        </span>
        <span>
          Distancia (Go gRPC): <b>{formatDistance(saga.distanceMeters)}</b> · Cotización:
          {" "}
          <b>{formatMoney(saga.quotedAmountCents)}</b>
        </span>
      </div>
      {polling ? (
        <span className={styles.polling}>Consultando estado… (RabbitMQ / outbox)</span>
      ) : null}
      {pollError ? <span className={styles.polling}>{pollError}</span> : null}
    </section>
  );
}
