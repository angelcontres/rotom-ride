import { useMemo, useState } from "react";
import { useRoutes } from "../../../shared/hooks/useRoutes";
import { useSelection } from "../../../app/providers/SelectionContext";
import { CarbookMap, type MapMarker, type MapPolyline } from "../../../shared/components/CarbookMap";
import { RouteCard } from "../components/RouteCard";
import { haversineMeters } from "../../../shared/utils/formatters";
import type { RouteResponse } from "../../../shared/api/types";
import styles from "./RoutesPage.module.css";

const LINE_GREEN = "#4ade80";
const LINE_GRAY = "#9298a4";
const LINE_RED = "#f26b5b";

interface ScoredRoute {
  route: RouteResponse;
  /** Distancia al destino: es el criterio que evalúa el servidor gRPC de Go (route_end_*). */
  distanceToEnd: number | null;
  withinRange: boolean;
}

/** W02 · Rutas en mapa: clic fija la bajada, ordena por cercanía y resalta el radio de desvío. */
export function RoutesPage({ onNavigate }: { onNavigate: (view: "cabina") => void }) {
  const { routes, loading, error, reload } = useRoutes();
  const { dropoff, setDropoff, setSelectedRouteId } = useSelection();
  const [query, setQuery] = useState("");
  const [onlyInRange, setOnlyInRange] = useState(false);

  const scored: ScoredRoute[] = useMemo(() => {
    const list = routes.map((route) => {
      const distanceToEnd = dropoff
        ? haversineMeters(dropoff.lat, dropoff.lng, route.endLat, route.endLng)
        : null;
      return {
        route,
        distanceToEnd,
        withinRange: distanceToEnd !== null && distanceToEnd <= route.maxDetourMeters,
      };
    });
    if (dropoff) list.sort((a, b) => (a.distanceToEnd ?? Infinity) - (b.distanceToEnd ?? Infinity));
    return list;
  }, [routes, dropoff]);

  const visible = scored.filter((item) => {
    if (onlyInRange && dropoff && !item.withinRange) return false;
    const needle = query.trim().toLocaleLowerCase();
    if (!needle) return true;
    const haystack = `${item.route.originName} ${item.route.destinationName} ${item.route.driverName} ${item.route.vehicleLabel}`.toLocaleLowerCase();
    return haystack.includes(needle);
  });

  const polylines: MapPolyline[] = scored.map(({ route, withinRange }) => ({
    id: route.id,
    points: [
      ...route.waypoints.map((wp) => [wp.lat, wp.lng] as [number, number]),
      [route.endLat, route.endLng] as [number, number],
    ],
    color: !dropoff ? LINE_GRAY : withinRange ? LINE_GREEN : LINE_RED,
  }));

  const markers: MapMarker[] = [
    ...routes.flatMap((route) =>
      route.waypoints.map((wp, i) => ({
        id: `${route.id}-wp-${i}`,
        lat: wp.lat,
        lng: wp.lng,
      })),
    ),
    ...(dropoff
      ? [{ id: "dropoff", lat: dropoff.lat, lng: dropoff.lng, label: "Tu bajada", tone: "red" as const }]
      : []),
  ];

  const viewInCabin = (routeId: string) => {
    setSelectedRouteId(routeId);
    onNavigate("cabina");
  };

  return (
    <div className={styles.page}>
      <div className={styles.head}>
        <h1>Búsqueda por cercanía</h1>
        <p>Encuentra quién pasa cerca de tu casa. Clic en el mapa para fijar tu punto de bajada.</p>
      </div>

      {error ? (
        <div className={styles.banner} role="alert">
          {error}{" "}
          <button type="button" className={styles.ghostBtn} onClick={reload}>
            Reintentar
          </button>
        </div>
      ) : null}

      <div className={styles.layout}>
        <div>
          <div className={styles.mapBox}>
            <CarbookMap
              ariaLabel="Mapa de rutas publicadas. Haz clic para fijar tu punto de bajada."
              markers={markers}
              polylines={polylines}
              onMapClick={(lat, lng) => setDropoff({ lat, lng })}
            />
          </div>
          <p className={styles.mapHint}>
            {dropoff
              ? `Bajada fijada en ${dropoff.lat.toFixed(5)}, ${dropoff.lng.toFixed(5)}. La distancia mostrada es al destino de cada ruta, el mismo criterio que evalúa el gRPC de Go al pedir cupo.`
              : "Sin bajada fijada: haz clic en el mapa para ordenar las rutas por cercanía al destino."}
          </p>
        </div>

        <div className={styles.panel}>
          <div className={styles.searchRow}>
            <input
              className={styles.searchInput}
              type="search"
              placeholder="Escribe dirección o referencia…"
              aria-label="Buscar por referencia en las rutas publicadas"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
            />
          </div>
          <div className={styles.countLine}>
            <span className="tabular-nums">
              {visible.length} ruta(s) · {routes.length} total
            </span>
            <label className={styles.toggle}>
              <input
                type="checkbox"
                checked={onlyInRange}
                disabled={!dropoff}
                onChange={(e) => setOnlyInRange(e.target.checked)}
              />
              Solo dentro del radio
            </label>
          </div>

          {loading ? <p className={styles.empty}>Cargando rutas…</p> : null}
          {!loading && visible.length === 0 ? (
            <p className={styles.empty}>Ninguna ruta coincide con el filtro actual.</p>
          ) : null}

          {visible.map(({ route, distanceToEnd, withinRange }) => (
            <RouteCard
              key={route.id}
              route={route}
              distanceToEnd={distanceToEnd}
              withinRange={withinRange}
              onViewInCabin={viewInCabin}
            />
          ))}
        </div>
      </div>
    </div>
  );
}
