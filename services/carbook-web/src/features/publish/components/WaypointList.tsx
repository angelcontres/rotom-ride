import styles from "./WaypointList.module.css";

export interface DraftWaypoint {
  key: number;
  name: string;
  lat: number;
  lng: number;
}

interface WaypointListProps {
  points: DraftWaypoint[];
  error?: string;
  onRename: (key: number, name: string) => void;
  onRemove: (key: number) => void;
}

/** Sección de puntos trazados: etiqueta, hint vacío, lista editable, derivado y error 422. */
export function WaypointList({ points, error, onRename, onRemove }: WaypointListProps) {
  const last = points[points.length - 1];

  return (
    <div>
      <span className={styles.sectionLabel}>Puntos de la ruta</span>
      {points.length === 0 ? (
        <p className={styles.derived}>Haz clic en el mapa para marcar el origen.</p>
      ) : (
        <>
          <div className={styles.pointsList}>
            {points.map((point, i) => (
              <div className={styles.pointRow} key={point.key}>
                <span className={styles.pointBadge}>
                  {i === 0 ? "Origen" : i === points.length - 1 ? "Destino" : `Parada ${i}`}
                </span>
                <input
                  className={styles.pointName}
                  aria-label={`Nombre del punto ${i + 1}`}
                  value={point.name}
                  onChange={(e) => onRename(point.key, e.target.value)}
                />
                <button
                  type="button"
                  className={styles.removeBtn}
                  aria-label={`Quitar punto ${i + 1}`}
                  onClick={() => onRemove(point.key)}
                >
                  Quitar
                </button>
              </div>
            ))}
          </div>
          <p className={styles.derived}>
            {points[0].name} → {last.name} · destino {last.lat.toFixed(5)}, {last.lng.toFixed(5)}
          </p>
        </>
      )}
      {error ? <span className={styles.fieldError}>{error}</span> : null}
    </div>
  );
}
