import type { RouteResponse } from "../../../shared/api/types";
import styles from "./RouteTrayect.module.css";

interface RouteTrayectProps {
  route: RouteResponse;
  dropoffDistance: number | null;
  requestBusy: boolean;
  polling: boolean;
  simulateTransient: boolean;
  simulatePermanent: boolean;
  onRequest: () => void;
  onToggleTransient: (value: boolean) => void;
  onTogglePermanent: (value: boolean) => void;
  onChooseOnMap: () => void;
}

function initials(name: string): string {
  return name
    .split(" ")
    .slice(0, 2)
    .map((part) => part[0] ?? "")
    .join("")
    .toUpperCase();
}

/** Franja de trayecto del hero: conductor, chip de bajada, Pedir cupo y simuladores P05/P06. */
export function RouteTrayect(props: RouteTrayectProps) {
  const { route } = props;
  const noSeats = route.availableSeats <= 0;

  return (
    <>
      <div className={styles.trayect}>
        <span className={styles.avatar} aria-hidden="true">
          {initials(route.driverName)}
        </span>
        <div className={styles.routeNames}>
          <b>
            {route.originName} → {route.destinationName}
          </b>
          <span className={styles.routeMeta}>
            {route.driverName} · {route.vehicleLabel} · {route.availableSeats} cupo(s) disponible(s)
          </span>
        </div>
        <span className={`${styles.chip} ${props.dropoffDistance !== null ? styles.chipOk : ""}`}>
          {props.dropoffDistance !== null
            ? `✓ Bajada a ${Math.round(props.dropoffDistance)} m del destino`
            : "Bajada en el destino de la ruta"}
        </span>
        <button
          type="button"
          className={styles.requestBtn}
          disabled={props.requestBusy || props.polling || noSeats}
          onClick={props.onRequest}
        >
          {noSeats ? "Sin cupos" : props.requestBusy ? "Enviando…" : "Pedir cupo"}
        </button>
      </div>

      <div className={styles.simRow}>
        <label>
          <input
            type="checkbox"
            checked={props.simulateTransient}
            onChange={(e) => props.onToggleTransient(e.target.checked)}
          />
          Simular error transitorio (P05)
        </label>
        <label>
          <input
            type="checkbox"
            checked={props.simulatePermanent}
            onChange={(e) => props.onTogglePermanent(e.target.checked)}
          />
          Simular error permanente → DLQ (P06)
        </label>
        <button type="button" className={styles.ghostBtn} onClick={props.onChooseOnMap}>
          Elegir bajada en el mapa
        </button>
      </div>
    </>
  );
}
