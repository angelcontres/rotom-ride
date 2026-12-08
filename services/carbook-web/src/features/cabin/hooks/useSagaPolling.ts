import { useEffect, useRef, useState } from "react";
import { getRideRequest } from "../../../shared/api/rideRequests";
import {
  SAGA_TERMINAL_STATUSES,
  type RideRequestResponse,
} from "../../../shared/api/types";

const POLL_INTERVAL_MS = 1500;
const MAX_POLLS = 40; // ~60 s: la compensación (P01/P07) converge en segundos.

/**
 * Polling controlado sobre GET /api/v1/ride-requests/{id} tras el 202 (ADR-007):
 * se cancela al llegar a un estado terminal o al desmontar.
 */
export function useSagaPolling(requestId: string | null): {
  saga: RideRequestResponse | null;
  polling: boolean;
  pollError: string | null;
} {
  const [saga, setSaga] = useState<RideRequestResponse | null>(null);
  const [polling, setPolling] = useState(false);
  const [pollError, setPollError] = useState<string | null>(null);
  const timerRef = useRef<number | null>(null);

  useEffect(() => {
    if (!requestId) return;
    let cancelled = false;
    let attempts = 0;
    setPolling(true);
    setPollError(null);

    const tick = async () => {
      attempts += 1;
      try {
        const fresh = await getRideRequest(requestId);
        if (cancelled) return;
        setSaga(fresh);
        if (SAGA_TERMINAL_STATUSES.includes(fresh.status) || attempts >= MAX_POLLS) {
          setPolling(false);
          return;
        }
      } catch {
        if (cancelled) return;
        setPollError("No se pudo consultar el estado de la Saga; reintentando…");
        if (attempts >= MAX_POLLS) {
          setPolling(false);
          return;
        }
      }
      timerRef.current = window.setTimeout(tick, POLL_INTERVAL_MS);
    };

    void tick();
    return () => {
      cancelled = true;
      if (timerRef.current) window.clearTimeout(timerRef.current);
      setPolling(false);
    };
  }, [requestId]);

  return { saga, polling, pollError };
}
