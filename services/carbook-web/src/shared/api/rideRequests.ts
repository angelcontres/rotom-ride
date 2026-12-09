import { httpClient } from "./httpClient";
import type {
  CreateRideRequestPayload,
  RideRequestResponse,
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

/** GET /api/v1/ride-requests/{requestId}: estado persistido de la Saga. */
export function getRideRequest(requestId: string): Promise<RideRequestResponse> {
  return httpClient.get<RideRequestResponse>(
    `/api/v1/ride-requests/${encodeURIComponent(requestId)}`,
  );
}
