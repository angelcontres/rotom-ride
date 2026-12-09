import { useCallback, useEffect, useState } from "react";
import { ApiError } from "../../../shared/api/httpClient";
import { listRideRequests } from "../../../shared/api/rideRequests";
import type { RideRequestResponse } from "../../../shared/api/types";

export interface RideHistoryState {
  items: RideRequestResponse[];
  loading: boolean;
  /** Error tipado: status 404 = endpoint CBK-25 aún no desplegado (sin datos de ejemplo). */
  error: { message: string; status: number } | null;
  retry: () => void;
}

/**
 * Historial persistido del Portal (CBK-27/P11): GET /api/v1/ride-requests
 * filtrado por passengerId. Al montar (o al cambiar de pasajero/tick) recupera
 * el estado real desde rides-service, sin depender del estado en memoria.
 */
export function useRideHistory(passengerId: string, reloadTick: number): RideHistoryState {
  const [items, setItems] = useState<RideRequestResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<RideHistoryState["error"]>(null);
  const [tick, setTick] = useState(0);

  const retry = useCallback(() => setTick((value) => value + 1), []);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    listRideRequests({ passengerId })
      .then((result) => {
        if (cancelled) return;
        setItems(result);
        setError(null);
      })
      .catch((err: unknown) => {
        if (cancelled) return;
        setItems([]);
        setError(
          err instanceof ApiError
            ? { message: err.message, status: err.status }
            : { message: "No se pudo cargar tu historial.", status: 0 },
        );
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [passengerId, reloadTick, tick]);

  return { items, loading, error, retry };
}
