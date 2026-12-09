import { httpClient } from "./httpClient";
import type {
  CreateRideRequestPayload,
  RideRequestResponse,
  RideRequestStatus,
  RideRequestSummary,
} from "./types";

/**
 * POST /api/v1/ride-requests (202 SEAT_RESERVED).
 * La Saga continúa asíncrona (RabbitMQ): el estado final se confirma con polling
 * a GET /api/v1/ride-requests/{requestId}. Errores: 409 sin cupos, 422 fuera de
 * radio, 503 Go/Python caído (P10).
 */
export function createRideRequest(
  payload: CreateRideRequestPayload,
): Promise<RideRequestResponse> {
  return httpClient.post<RideRequestResponse>("/api/v1/ride-requests", payload);
}

export interface ListRideRequestsParams {
  passengerId?: string;
  status?: RideRequestStatus;
}

/**
 * GET /api/v1/ride-requests (CBK-25/P11): historial persistido ordenado por
 * createdAt DESC, filtrable por passengerId/status. Es la fuente para
 * recuperar el estado real tras recargar o reabrir la app.
 */
export function listRideRequests(
  params: ListRideRequestsParams = {},
): Promise<RideRequestResponse[]> {
  const query = new URLSearchParams();
  if (params.passengerId) query.set("passengerId", params.passengerId);
  if (params.status) query.set("status", params.status);
  const suffix = query.toString() ? `?${query.toString()}` : "";
  return httpClient.get<RideRequestResponse[]>(`/api/v1/ride-requests${suffix}`);
}

/** GET /api/v1/ride-requests/summary (CBK-25): conteos reales por estado + outbox PENDING. */
export function getRideRequestSummary(): Promise<RideRequestSummary> {
  return httpClient.get<RideRequestSummary>("/api/v1/ride-requests/summary");
}

/** GET /api/v1/ride-requests/{requestId}: estado persistido de la Saga. */
export function getRideRequest(requestId: string): Promise<RideRequestResponse> {
  return httpClient.get<RideRequestResponse>(
    `/api/v1/ride-requests/${encodeURIComponent(requestId)}`,
  );
}
