import type { RouteResponse } from "../../../shared/api/types";
import { formatDistance, formatTime } from "../../../shared/utils/formatters";
import styles from "./RouteCard.module.css";

interface RouteCardProps {
  route: RouteResponse;
  distanceToEnd: number | null;
  withinRange: boolean;
  onViewInCabin: (routeId: string) => void;
}

/** Tarjeta de ruta en W02: trayecto, chips de distancia y acceso a la cabina. */
export function RouteCard({ route, distanceToEnd, withinRange, onViewInCabin }: RouteCardProps) {
  return (
    <article
      className={`${styles.card} ${withinRange ? styles.cardInRange : ""}`}
      aria-label={`Ruta ${route.originName} hacia ${route.destinationName}`}
    >
      <div className={styles.cardTop}>
        <span className={styles.cardTitle}>
          {route.originName} → {route.destinationName}
        </span>
        <span className={`${styles.distChip} ${withinRange ? styles.distOk : ""}`}>
          {distanceToEnd !== null ? formatDistance(distanceToEnd) : "sin bajada"}
        </span>
      </div>
      <span className={styles.cardMeta}>
        {route.driverName} · {formatTime(route.departureTime)} · {route.availableSeats}/
        {route.totalSeats} cupos · aporte $ {(route.contributionCents / 100).toFixed(2)}
      </span>
      <div className={styles.cardActions}>
        <button
          type="button"
          className={styles.ghostBtn}
          onClick={() => onViewInCabin(route.id)}
        >
          Ver en cabina
        </button>
      </div>
    </article>
  );
}
