import { httpClient } from "./httpClient";
import type { CreateRouteRequest, RouteResponse } from "./types";

/** GET /api/v1/routes vía api-gateway -> rides-service (Java). */
export function listRoutes(): Promise<RouteResponse[]> {
  return httpClient.get<RouteResponse[]>("/api/v1/routes");
}

/** POST /api/v1/routes vía api-gateway -> rides-service (Java). 201 con la ruta creada. */
export function createRoute(payload: CreateRouteRequest): Promise<RouteResponse> {
  return httpClient.post<RouteResponse>("/api/v1/routes", payload);
}
