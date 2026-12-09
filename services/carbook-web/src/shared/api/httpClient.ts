import type { ApiErrorBody } from "./types";

/**
 * Única instancia HTTP de la SPA (skill react-frontend §3):
 * - Base: mismo origen (Nginx hace proxy /api/ -> api-gateway:8080; en dev, Vite proxy).
 * - Intercepta 422 (errores por campo), 409, 503 y errores de red con ApiError tipado.
 * - Propaga correlationId en cabecera cuando el caller ya lo conoce.
 */
export class ApiError extends Error {
  readonly status: number;
  readonly body: ApiErrorBody | null;
  /** Errores por campo del backend (422 de Java/Python): { campo: ["mensaje", ...] }. */
  readonly fieldErrors: Record<string, string[]>;

  constructor(status: number, message: string, body: ApiErrorBody | null) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.body = body;
    this.fieldErrors = body?.errors ?? {};
  }

  fieldError(field: string): string | undefined {
    return this.fieldErrors[field]?.[0];
  }
}

interface RequestOptions {
  correlationId?: string;
  signal?: AbortSignal;
}

async function parseBody(response: Response): Promise<unknown> {
  const text = await response.text();
  if (!text) return null;
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return { message: text };
  }
}

async function request<T>(method: string, path: string, body?: unknown, options?: RequestOptions): Promise<T> {
  const headers: Record<string, string> = { Accept: "application/json" };
  if (body !== undefined) headers["Content-Type"] = "application/json";
  if (options?.correlationId) headers["X-Correlation-Id"] = options.correlationId;

  let response: Response;
  try {
    response = await fetch(path, {
      method,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
      signal: options?.signal,
    });
  } catch (err) {
    if (err instanceof DOMException && err.name === "AbortError") throw err;
    throw new ApiError(0, "Sin conexión con el api-gateway. Verifica que el stack esté levantado.", null);
  }

  const payload = await parseBody(response);
  if (!response.ok) {
    const errorBody = (payload ?? null) as ApiErrorBody | null;
    const fallback =
      response.status === 409
        ? "Conflicto: la ruta ya no tiene cupos disponibles."
        : response.status === 422
          ? "Datos inválidos o punto de bajada fuera del radio de desvío."
          : response.status === 503
            ? "Servicio no disponible (dependencia caída o timeout). Intenta de nuevo."
            : `Error ${response.status} del gateway.`;
    throw new ApiError(response.status, errorBody?.message ?? fallback, errorBody);
  }
  return payload as T;
}

export const httpClient = {
  get<T>(path: string, options?: RequestOptions): Promise<T> {
    return request<T>("GET", path, undefined, options);
  },
  post<T>(path: string, body: unknown, options?: RequestOptions): Promise<T> {
    return request<T>("POST", path, body, options);
  },
};
