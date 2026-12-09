import { useEffect, useMemo, useRef, useState } from "react";
import { Clock3, DollarSign, MapPin, Users } from "lucide-react";
import { useRoutes } from "../../../shared/hooks/useRoutes";
import { useSelection } from "../../../app/providers/SelectionContext";
import { createRideRequest } from "../../../shared/api/rideRequests";
import { ApiError } from "../../../shared/api/httpClient";
import {
  SAGA_TERMINAL_STATUSES,
  type RideRequestResponse,
} from "../../../shared/api/types";
import { KpiCard } from "../../../shared/components/KpiCard";
import { CapacityBar } from "../../../shared/components/CapacityBar";
import { useToast } from "../../../shared/components/Toast";
import {
  formatDistance,
  formatMoney,
  formatTime,
  haversineMeters,
} from "../../../shared/utils/formatters";
import { useSagaPolling } from "../hooks/useSagaPolling";
import { useRideHistory } from "../hooks/useRideHistory";
import { CabinHero } from "../components/CabinHero";
import { RideHistoryPanel } from "../components/RideHistoryPanel";
import { RideStatusPanel } from "../components/RideStatusPanel";
import styles from "./CabinPage.module.css";

interface CabinPageProps {
  onNavigate: (view: "rutas" | "publicar") => void;
}

/** W01 · Cabina: KPIs reales de la ruta elegida + POST /ride-requests con polling de la Saga. */
export function CabinPage({ onNavigate }: CabinPageProps) {
  const { routes, loading, error, reload } = useRoutes();
  const { passengerId, dropoff, selectedRouteId, setSelectedRouteId } = useSelection();
  const { showToast } = useToast();

  const [requestId, setRequestId] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [requestError, setRequestError] = useState<string | null>(null);
  const [simulateTransient, setSimulateTransient] = useState(false);
  const [simulatePermanent, setSimulatePermanent] = useState(false);
  const { saga, polling, pollError } = useSagaPolling(requestId);
  const [historyTick, setHistoryTick] = useState(0);
  const {
    items: history,
    loading: historyLoading,
    error: historyError,
    retry: retryHistory,
  } = useRideHistory(passengerId, historyTick);
  const notifiedRef = useRef<string | null>(null);

  const routeIndex = useMemo(() => {
    const idx = routes.findIndex((route) => route.id === selectedRouteId);
    return idx >= 0 ? idx : 0;
  }, [routes, selectedRouteId]);
  const route = routes[routeIndex];

  useEffect(() => {
    if (routes.length > 0 && !routes.some((r) => r.id === selectedRouteId)) {
      setSelectedRouteId(routes[0].id);
    }
  }, [routes, selectedRouteId, setSelectedRouteId]);

  useEffect(() => {
    if (!saga || notifiedRef.current === saga.requestId) return;
    if (!SAGA_TERMINAL_STATUSES.includes(saga.status)) return;
    notifiedRef.current = saga.requestId;
    reload();
    setHistoryTick((tick) => tick + 1);
    if (saga.status === "CONFIRMED") showToast("Cupo confirmado: la Saga llegó a CONFIRMED.");
    else if (saga.status === "CANCELLED_COMPENSATED")
      showToast("Aporte rechazado: la Saga compensó el cupo (CANCELLED_COMPENSATED).", "warn");
    else showToast(`Solicitud rechazada: ${saga.failureReason ?? saga.status}`, "error");
  }, [saga, reload, showToast]);

  const effectiveDropoff = dropoff ?? (route ? { lat: route.endLat, lng: route.endLng } : null);
  const dropoffDistance =
    route && dropoff
      ? haversineMeters(dropoff.lat, dropoff.lng, route.endLat, route.endLng)
      : null;

  const stepRoute = (delta: number) => {
    if (routes.length === 0) return;
    const next = routes[(routeIndex + delta + routes.length) % routes.length];
    setSelectedRouteId(next.id);
  };

  const handleRequest = async () => {
    if (!route || !effectiveDropoff) return;
    setBusy(true);
    setRequestError(null);
    try {
      const created: RideRequestResponse = await createRideRequest({
        routeId: route.id,
        passengerId,
        dropoffLat: effectiveDropoff.lat,
        dropoffLng: effectiveDropoff.lng,
        simulateTransientError: simulateTransient,
        simulatePermanentError: simulatePermanent,
      });
      setRequestId(created.requestId);
      setHistoryTick((tick) => tick + 1);
      showToast("Solicitud aceptada (202). Observando la Saga…");
    } catch (err) {
      if (err instanceof ApiError) {
        const distance = err.body?.distanceMeters;
        setRequestError(
          typeof distance === "number"
            ? `${err.message} Distancia evaluada por Go: ${formatDistance(distance)}.`
            : err.message,
        );
      } else {
        setRequestError("No se pudo enviar la solicitud.");
      }
    } finally {
      setBusy(false);
    }
  };

  if (loading) return <p>Cargando rutas publicadas…</p>;
  if (error) {
    return (
      <div className={styles.banner} role="alert">
        {error}{" "}
        <button type="button" className={styles.ghostBtn} onClick={reload}>
          Reintentar
        </button>
      </div>
    );
  }
  if (!route) {
    return (
      <div className={styles.empty}>
        <p>Aún no hay rutas publicadas en la biblioteca.</p>
        <button type="button" className={styles.ghostBtn} onClick={() => onNavigate("publicar")}>
          Publicar la primera ruta
        </button>
      </div>
    );
  }

  return (
    <div className={styles.page}>
      <div className={styles.kpiRow}>
        <KpiCard label="Salida" icon={<Clock3 size={14} strokeWidth={1.75} aria-hidden="true" />} unit="hrs">
          {formatTime(route.departureTime)}
        </KpiCard>
        <KpiCard label="Desvío máx." icon={<MapPin size={14} strokeWidth={1.75} aria-hidden="true" />} unit="m">
          {route.maxDetourMeters}
        </KpiCard>
        <KpiCard label="Aporte" icon={<DollarSign size={14} strokeWidth={1.75} aria-hidden="true" />} unit="USD">
          {formatMoney(route.contributionCents)}
        </KpiCard>
        <KpiCard
          label="Cupos"
          icon={<Users size={14} strokeWidth={1.75} aria-hidden="true" />}
          foot={<CapacityBar available={route.availableSeats} total={route.totalSeats} />}
        >
          <span className="tabular-nums">
            {route.availableSeats} / {route.totalSeats}
          </span>
        </KpiCard>
      </div>

      <CabinHero
        route={route}
        routes={routes}
        dropoffDistance={dropoffDistance}
        requestBusy={busy}
        polling={polling}
        simulateTransient={simulateTransient}
        simulatePermanent={simulatePermanent}
        onStep={stepRoute}
        onSelect={setSelectedRouteId}
        onRequest={handleRequest}
        onToggleTransient={setSimulateTransient}
        onTogglePermanent={setSimulatePermanent}
        onChooseOnMap={() => onNavigate("rutas")}
      />

      {requestError ? (
        <div className={styles.banner} role="alert">
          {requestError}
        </div>
      ) : null}

      {saga ? <RideStatusPanel saga={saga} polling={polling} pollError={pollError} /> : null}

      <RideHistoryPanel
        items={history}
        loading={historyLoading}
        error={historyError}
        selectedRequestId={requestId}
        onRetry={retryHistory}
        onSelect={(item) => setRequestId(item.requestId)}
      />
    </div>
  );
}
