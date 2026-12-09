import type { RideRequestStatus } from "../api/types";

/**
 * Agrupación visual del Portal (CBK-27/P11): pendientes, completadas, fallidas
 * y compensadas. No inventa estados: mapea los literales de RideRequestStatus.
 */
export type SagaBucket = "pending" | "completed" | "failed" | "compensated";

export const SAGA_BUCKET_LABELS: Record<SagaBucket, string> = {
  pending: "Pendientes",
  completed: "Completadas",
  failed: "Fallidas",
  compensated: "Compensadas",
};

export const SAGA_BUCKET_ORDER: SagaBucket[] = [
  "pending",
  "completed",
  "failed",
  "compensated",
];

export function sagaBucketOf(status: RideRequestStatus): SagaBucket {
  switch (status) {
    case "PENDING_VALIDATION":
    case "SEAT_RESERVED":
      return "pending";
    case "CONFIRMED":
      return "completed";
    case "FAILED_VALIDATION":
      return "failed";
    case "CANCELLED_COMPENSATED":
      return "compensated";
  }
}

/** Texto corto y estable para chips/badges del historial y del resumen. */
export const SAGA_STATUS_LABELS: Record<RideRequestStatus, string> = {
  PENDING_VALIDATION: "Pendiente de validación",
  SEAT_RESERVED: "Cupo reservado",
  CONFIRMED: "Confirmada",
  FAILED_VALIDATION: "Fallida",
  CANCELLED_COMPENSATED: "Compensada",
};
