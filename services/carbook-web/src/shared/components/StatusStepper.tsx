import { SAGA_STATUS_ORDER, type RideRequestStatus } from "../api/types";
import styles from "./StatusStepper.module.css";

/**
 * Máquina de estados de la Saga tal cual docs/SAD/02:
 * PENDING_VALIDATION -> SEAT_RESERVED -> CONFIRMED, con salidas
 * FAILED_VALIDATION y CANCELLED_COMPENSATED. No se inventan estados.
 */
export function StatusStepper({
  status,
  failureReason,
}: {
  status: RideRequestStatus;
  failureReason?: string | null;
}) {
  const failed = status === "FAILED_VALIDATION";
  const cancelled = status === "CANCELLED_COMPENSATED";
  const reachedIndex = failed
    ? 0
    : SAGA_STATUS_ORDER.indexOf(cancelled ? "SEAT_RESERVED" : status);

  return (
    <div className={styles.stepper} aria-live="polite">
      <div className={styles.steps}>
        {SAGA_STATUS_ORDER.map((step, i) => (
          <span key={step} style={{ display: "inline-flex", alignItems: "center", gap: 8 }}>
            {i > 0 ? (
              <span className={styles.arrow} aria-hidden="true">
                →
              </span>
            ) : null}
            <span
              className={`${styles.step} ${i < reachedIndex ? styles.stepDone : ""} ${
                i === reachedIndex && !failed ? styles.stepCurrent : ""
              }`}
            >
              {step}
            </span>
          </span>
        ))}
        {failed ? <span className={styles.failed}>FAILED_VALIDATION</span> : null}
        {cancelled ? <span className={styles.cancelled}>CANCELLED_COMPENSATED</span> : null}
      </div>
      {failureReason ? <p className={styles.reason}>{failureReason}</p> : null}
    </div>
  );
}
