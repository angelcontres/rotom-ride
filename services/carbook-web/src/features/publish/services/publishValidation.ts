import type { DraftWaypoint } from "../components/WaypointList";

/** Espejo cliente de las reglas de CreateRouteRequest (Java 422); el servidor sigue mandando. */
export const DRIVER_ID_RE = /^[A-Za-z0-9_-]+$/;
export const DRIVER_NAME_RE = /^[\p{L}]+(?:[ '\-][\p{L}]+)*$/u;

export interface PublishDraft {
  driverId: string;
  driverName: string;
  vehicleLabel: string;
  departureTime: string;
  totalSeats: string;
  maxDetour: string;
  contribution: string;
  points: DraftWaypoint[];
}

export function validatePublishDraft(draft: PublishDraft): Record<string, string> {
  const errors: Record<string, string> = {};
  if (!DRIVER_ID_RE.test(draft.driverId.trim()))
    errors.driverId = "Usa letras, números, guiones o guion bajo.";
  if (!DRIVER_NAME_RE.test(draft.driverName.trim()) || draft.driverName.trim().length < 2)
    errors.driverName = "Escribe el nombre y apellido del conductor (solo letras).";
  if (!draft.vehicleLabel.trim()) errors.vehicleLabel = "Indica el vehículo (ej. Crossover Azul).";
  if (!draft.departureTime.trim()) errors.departureTime = "Indica la hora de salida.";
  const seats = Number(draft.totalSeats);
  if (!Number.isInteger(seats) || seats < 1 || seats > 20)
    errors.totalSeats = "Entre 1 y 20 cupos.";
  const detour = Number(draft.maxDetour);
  if (!Number.isFinite(detour) || detour < 1 || detour > 50000)
    errors.maxDetourMeters = "Entre 1 y 50000 metros.";
  const money = Number(draft.contribution);
  if (!Number.isFinite(money) || money < 0 || money > 1000)
    errors.contributionCents = "Aporte entre $0.00 y $1000.00.";
  if (draft.points.length < 2) errors.waypoints = "Traza al menos 2 puntos: origen y destino.";
  else if (draft.points.some((p) => !p.name.trim()))
    errors.waypoints = "Cada punto necesita un nombre.";
  return errors;
}
