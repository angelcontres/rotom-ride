import { useMemo, useState } from "react";
import { CarbookMap, type MapMarker, type MapPolyline } from "../../../shared/components/CarbookMap";
import { createRoute } from "../../../shared/api/routes";
import { ApiError } from "../../../shared/api/httpClient";
import { useSelection } from "../../../app/providers/SelectionContext";
import { useToast } from "../../../shared/components/Toast";
import { FormField } from "../components/FormField";
import { WaypointList, type DraftWaypoint } from "../components/WaypointList";
import { validatePublishDraft } from "../services/publishValidation";
import styles from "./PublishPage.module.css";

/** W03 · Publicar: trazado Origen → waypoints → Destino en mapa + POST /api/v1/routes. */
export function PublishPage({ onNavigate }: { onNavigate: (view: "cabina") => void }) {
  const { showToast } = useToast();
  const { setSelectedRouteId, setDropoff } = useSelection();

  const [driverId, setDriverId] = useState("driver-mateo");
  const [driverName, setDriverName] = useState("");
  const [vehicleLabel, setVehicleLabel] = useState("");
  const [departureTime, setDepartureTime] = useState("17:30");
  const [totalSeats, setTotalSeats] = useState("3");
  const [maxDetour, setMaxDetour] = useState("500");
  const [contribution, setContribution] = useState("1.00");
  const [points, setPoints] = useState<DraftWaypoint[]>([]);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [banner, setBanner] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const last = points[points.length - 1];

  const polylines: MapPolyline[] = useMemo(
    () =>
      points.length > 1
        ? [{ id: "draft", points: points.map((p) => [p.lat, p.lng] as [number, number]), color: "#4ade80" }]
        : [],
    [points],
  );

  const markers: MapMarker[] = points.map((point, i) => ({
    id: `draft-${point.key}`,
    lat: point.lat,
    lng: point.lng,
    label: point.name,
    tone: i === 0 ? "green" : i === points.length - 1 ? "red" : "amber",
  }));

  const addPoint = (lat: number, lng: number) => {
    setPoints((current) => [
      ...current,
      { key: Date.now() + current.length, name: `Punto ${current.length + 1}`, lat, lng },
    ]);
  };

  const handleSubmit = async () => {
    setBanner(null);
    const errors = validatePublishDraft({
      driverId, driverName, vehicleLabel, departureTime, totalSeats, maxDetour, contribution, points,
    });
    setFieldErrors(errors);
    if (Object.keys(errors).length > 0 || !last) return;

    setSubmitting(true);
    try {
      const created = await createRoute({
        driverId: driverId.trim(),
        driverName: driverName.trim(),
        vehicleLabel: vehicleLabel.trim(),
        originName: points[0].name.trim(),
        destinationName: last.name.trim(),
        waypoints: points.map(({ name, lat, lng }) => ({ name: name.trim(), lat, lng })),
        endLat: last.lat,
        endLng: last.lng,
        maxDetourMeters: Math.round(Number(maxDetour)),
        contributionCents: Math.round(Number(contribution) * 100),
        totalSeats: Number(totalSeats),
        departureTime: departureTime.trim(),
      });
      setSelectedRouteId(created.id);
      setDropoff({ lat: created.endLat, lng: created.endLng });
      showToast("Ruta publicada en la biblioteca. Ábrela en la Cabina.");
      onNavigate("cabina");
    } catch (err) {
      if (err instanceof ApiError) {
        const mapped: Record<string, string> = {};
        for (const [field, messages] of Object.entries(err.fieldErrors)) {
          mapped[field] = messages[0] ?? "";
        }
        setFieldErrors(mapped);
        setBanner(mapped.waypoints ?? err.message);
      } else {
        setBanner("No se pudo publicar la ruta.");
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className={styles.page}>
      <div className={styles.head}>
        <h1>Estudiante conductor · Traza tu ruta en el mapa</h1>
        <p>Sin despachador: tú publicas, cada pasajero decide. Clic para marcar Origen → Destino.</p>
      </div>

      {banner ? (
        <div className={styles.banner} role="alert">
          {banner}
        </div>
      ) : null}

      <div className={styles.layout}>
        <div>
          <div className={styles.mapBox}>
            <CarbookMap
              ariaLabel="Mapa para trazar tu ruta: clic para agregar un punto."
              markers={markers}
              polylines={polylines}
              onMapClick={addPoint}
            />
          </div>
          <div className={styles.mapToolbar}>
            <span className="tabular-nums">{points.length} punto(s) trazados</span>
            <button
              type="button"
              className={styles.ghostBtn}
              disabled={points.length === 0}
              onClick={() => setPoints((current) => current.slice(0, -1))}
            >
              Deshacer
            </button>
            <button
              type="button"
              className={styles.ghostBtn}
              disabled={points.length === 0}
              onClick={() => setPoints([])}
            >
              Limpiar
            </button>
          </div>
        </div>

        <form
          className={styles.form}
          onSubmit={(e) => {
            e.preventDefault();
            void handleSubmit();
          }}
        >
          <div className={styles.fieldGrid}>
            <FormField id="driverId" label="Conductor (ID)" error={fieldErrors.driverId} value={driverId} onChange={(e) => setDriverId(e.target.value)} />
            <FormField id="driverName" label="Nombre del conductor" error={fieldErrors.driverName} value={driverName} onChange={(e) => setDriverName(e.target.value)} placeholder="Mateo Rojas" />
          </div>

          <FormField id="vehicleLabel" label="Vehículo" error={fieldErrors.vehicleLabel} value={vehicleLabel} onChange={(e) => setVehicleLabel(e.target.value)} placeholder="Crossover Azul" />

          <WaypointList
            points={points}
            error={fieldErrors.waypoints}
            onRename={(key, name) =>
              setPoints((current) => current.map((p) => (p.key === key ? { ...p, name } : p)))
            }
            onRemove={(key) => setPoints((current) => current.filter((p) => p.key !== key))}
          />

          <div className={styles.fieldGrid}>
            <FormField id="departureTime" label="Hora salida" error={fieldErrors.departureTime} value={departureTime} onChange={(e) => setDepartureTime(e.target.value)} placeholder="17:30" />
            <FormField id="totalSeats" label="Cupos libres" error={fieldErrors.totalSeats} type="number" min={1} max={20} step={1} value={totalSeats} onChange={(e) => setTotalSeats(e.target.value)} />
            <FormField id="maxDetour" label="Desvío máx (m)" error={fieldErrors.maxDetourMeters} type="number" min={1} max={50000} step={1} value={maxDetour} onChange={(e) => setMaxDetour(e.target.value)} />
            <FormField id="contribution" label="Aporte (USD)" error={fieldErrors.contributionCents} type="number" min={0} max={1000} step={0.01} value={contribution} onChange={(e) => setContribution(e.target.value)} />
          </div>

          <button type="submit" className={styles.submitBtn} disabled={submitting}>
            {submitting ? "Publicando…" : "Publicar en biblioteca"}
          </button>
        </form>
      </div>
    </div>
  );
}
