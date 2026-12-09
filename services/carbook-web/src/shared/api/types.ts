/**
 * Contratos REST alineados a docs/SAD/03 y a los DTO reales del backend:
 * rides-service (Java), contributions-service (Python) y audit-stream-service (Rust).
 */

export interface Waypoint {
  name: string;
  lat: number;
  lng: number;
}

export interface RouteResponse {
  id: string;
  driverId: string;
  driverName: string;
  vehicleLabel: string;
  originName: string;
  destinationName: string;
  waypoints: Waypoint[];
  endLat: number;
  endLng: number;
  maxDetourMeters: number;
  contributionCents: number;
  totalSeats: number;
  availableSeats: number;
  departureTime: string;
  createdAt: string;
}

export interface CreateRouteRequest {
  driverId: string;
  driverName: string;
  vehicleLabel: string;
  originName: string;
  destinationName: string;
  waypoints: Waypoint[];
  endLat: number;
  endLng: number;
  maxDetourMeters: number;
  contributionCents: number;
  totalSeats: number;
  departureTime: string;
}

/** Estados literales de la Saga según RideRequestStatus (Java) y docs/SAD/02. No inventar otros. */
export type RideRequestStatus =
  | "PENDING_VALIDATION"
  | "FAILED_VALIDATION"
  | "SEAT_RESERVED"
  | "CONFIRMED"
  | "CANCELLED_COMPENSATED";

export const SAGA_STATUS_ORDER: RideRequestStatus[] = [
  "PENDING_VALIDATION",
  "SEAT_RESERVED",
  "CONFIRMED",
];

export const SAGA_TERMINAL_STATUSES: RideRequestStatus[] = [
  "CONFIRMED",
  "CANCELLED_COMPENSATED",
  "FAILED_VALIDATION",
];

export interface CreateRideRequestPayload {
  routeId: string;
  passengerId: string;
  dropoffLat: number;
  dropoffLng: number;
  simulateTransientError: boolean;
  simulatePermanentError: boolean;
}

export interface RideRequestResponse {
  requestId: string;
  correlationId: string;
  routeId: string;
  passengerId: string;
  status: RideRequestStatus;
  distanceMeters: number | null;
  quotedAmountCents: number | null;
  failureReason: string | null;
  createdAt: string;
  updatedAt: string;
}

/** GET /api/v1/ride-requests/summary (CBK-25): conteos reales por estado + outbox PENDING. */
export interface RideRequestSummary {
  pendingValidation: number;
  seatReserved: number;
  confirmed: number;
  failedValidation: number;
  cancelledCompensated: number;
  outboxPending: number;
  total: number;
}

/** Salud real de un servicio según GET /api/v1/monitoring/overview (CBK-26). */
export interface ServiceHealth {
  name: string;
  status: "UP" | "DOWN" | string;
  latencyMs: number | null;
}

/** Cola RabbitMQ real (Management API) según el overview (CBK-26). */
export interface QueueStat {
  name: string;
  messagesReady: number;
  messagesUnacknowledged: number;
  messages: number;
}

/** GET /api/v1/monitoring/overview (CBK-26): cero datos simulados. */
export interface MonitoringOverview {
  generatedAt: string;
  services: ServiceHealth[];
  sagaSummary: RideRequestSummary | null;
  outboxPending: number | null;
  queuesReady: number;
  queuesUnacknowledged: number;
  dlqMessages: number;
  queues: QueueStat[];
}

export interface WalletResponse {
  studentId: string;
  displayName: string;
  balanceCents: number;
  updatedAt: string;
}

export interface AuditEvent {
  eventId: string;
  correlationId: string;
  eventType: string;
  routingKey: string;
  sourceService: string;
  payload: Record<string, unknown>;
  occurredAt: string;
  receivedAt: string;
  /** Intentos previos de la entrega (`x-retry-count` AMQP, CBK-26); null si no hubo reintentos. */
  retryCount: number | null;
  /** Muertes en cola asociadas (`x-death`); null si nunca fue dead-lettered. */
  xDeathCount: number | null;
}

export interface SagaTimeline {
  correlationId: string;
  count: number;
  events: AuditEvent[];
}

/** Forma de error del Gateway/servicios: { message, errors?: {campo: string[]}, ... } */
export interface ApiErrorBody {
  message?: string;
  errors?: Record<string, string[]>;
  service?: string;
  distanceMeters?: number;
  [key: string]: unknown;
}

/** Centro por defecto del mapa: el mismo del prototipo (Quito — Parque La Carolina, Ecuador). */
export const MAP_CENTER: [number, number] = [-0.1845, -78.484];
export const MAP_ZOOM = 13;

/** Billeteras semilla del contributions-service (scripts/seed.py). */
export const PASSENGERS = [
  { studentId: "student-ana", displayName: "Ana" },
  { studentId: "student-luis", displayName: "Luis" },
] as const;

export type PassengerId = (typeof PASSENGERS)[number]["studentId"];
