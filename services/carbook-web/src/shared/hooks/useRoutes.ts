import { useCallback, useEffect, useState } from "react";
import { listRoutes } from "../api/routes";
import type { RouteResponse } from "../api/types";
import { ApiError } from "../api/httpClient";

interface UseRoutesResult {
  routes: RouteResponse[];
  loading: boolean;
  error: string | null;
  reload: () => void;
}

/** Carga GET /api/v1/routes (vía gateway) y expone recarga manual tras publicar/pedir cupo. */
export function useRoutes(): UseRoutesResult {
  const [routes, setRoutes] = useState<RouteResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [nonce, setNonce] = useState(0);

  const reload = useCallback(() => setNonce((value) => value + 1), []);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    listRoutes()
      .then((data) => {
        if (cancelled) return;
        setRoutes(data);
        setError(null);
      })
      .catch((err: unknown) => {
        if (cancelled) return;
        setError(err instanceof ApiError ? err.message : "No se pudieron cargar las rutas.");
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [nonce]);

  return { routes, loading, error, reload };
}
