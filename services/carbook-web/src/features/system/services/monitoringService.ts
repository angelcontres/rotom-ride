import { httpClient } from "../../../shared/api/httpClient";
import type { MonitoringOverview } from "../../../shared/api/types";

/**
 * GET /api/v1/monitoring/overview vía api-gateway (CBK-26):
 * salud real y latencias de Java/Python/Go/RabbitMQ/Rust, conteos de Sagas
 * (rides-service) y mensajes de colas/DLQ (RabbitMQ Management). Cero mocks:
 * si el endpoint no responde, la UI muestra el error, nunca cifras de ejemplo.
 */
export function getMonitoringOverview(): Promise<MonitoringOverview> {
  return httpClient.get<MonitoringOverview>("/api/v1/monitoring/overview");
}
