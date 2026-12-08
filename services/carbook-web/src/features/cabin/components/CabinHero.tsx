import { ChevronLeft, ChevronRight } from "lucide-react";
import type { RouteResponse } from "../../../shared/api/types";
import { RouteTrayect } from "./RouteTrayect";
import styles from "./CabinHero.module.css";

interface CabinHeroProps {
  route: RouteResponse;
  routes: RouteResponse[];
  dropoffDistance: number | null;
  requestBusy: boolean;
  polling: boolean;
  simulateTransient: boolean;
  simulatePermanent: boolean;
  onStep: (delta: number) => void;
  onSelect: (routeId: string) => void;
  onRequest: () => void;
  onToggleTransient: (value: boolean) => void;
  onTogglePermanent: (value: boolean) => void;
  onChooseOnMap: () => void;
}

/** Hero de la cabina: vehículo y selector de rutas; la franja va en RouteTrayect. */
export function CabinHero(props: CabinHeroProps) {
  const { route, routes } = props;

  return (
    <section className={styles.hero} aria-label="Ruta seleccionada">
      <div className={styles.heroStage}>
        <button
          type="button"
          className={styles.navBtn}
          aria-label="Ruta anterior"
          disabled={routes.length < 2}
          onClick={() => props.onStep(-1)}
        >
          <ChevronLeft size={20} strokeWidth={1.75} aria-hidden="true" />
        </button>
        <img
          className={styles.heroImg}
          src="/assets/car-side.png"
          alt="Vista lateral del vehículo asignado a la ruta"
        />
        <button
          type="button"
          className={styles.navBtn}
          aria-label="Ruta siguiente"
          disabled={routes.length < 2}
          onClick={() => props.onStep(1)}
        >
          <ChevronRight size={20} strokeWidth={1.75} aria-hidden="true" />
        </button>
      </div>
      <div className={styles.dots} role="navigation" aria-label="Selector directo de rutas">
        {routes.map((candidate) => (
          <button
            key={candidate.id}
            type="button"
            className={`${styles.dot} ${candidate.id === route.id ? styles.dotActive : ""}`}
            aria-label={`Ver ruta de ${candidate.driverName}`}
            aria-current={candidate.id === route.id}
            onClick={() => props.onSelect(candidate.id)}
          />
        ))}
      </div>

      <RouteTrayect
        route={route}
        dropoffDistance={props.dropoffDistance}
        requestBusy={props.requestBusy}
        polling={props.polling}
        simulateTransient={props.simulateTransient}
        simulatePermanent={props.simulatePermanent}
        onRequest={props.onRequest}
        onToggleTransient={props.onToggleTransient}
        onTogglePermanent={props.onTogglePermanent}
        onChooseOnMap={props.onChooseOnMap}
      />
    </section>
  );
}
