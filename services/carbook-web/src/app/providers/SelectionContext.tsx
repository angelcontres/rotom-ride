import {
  createContext,
  useCallback,
  useContext,
  useMemo,
  useState,
  type ReactNode,
} from "react";
import {
  PASSENGERS,
  type PassengerId,
} from "../../shared/api/types";

export interface LatLng {
  lat: number;
  lng: number;
}

interface SelectionState {
  passengerId: PassengerId;
  setPassengerId: (id: PassengerId) => void;
  /** Punto de bajada fijado en W02 (o derivado de la ruta en W01). */
  dropoff: LatLng | null;
  setDropoff: (point: LatLng | null) => void;
  /** Ruta destacada en la cabina (W01) / elegida en el mapa (W02). */
  selectedRouteId: string | null;
  setSelectedRouteId: (id: string | null) => void;
}

const SelectionContext = createContext<SelectionState | null>(null);

/** Estado global mínimo de la SPA (sin librería de estado, según skill react-frontend). */
export function SelectionProvider({ children }: { children: ReactNode }) {
  const [passengerId, setPassengerId] = useState<PassengerId>(PASSENGERS[0].studentId);
  const [dropoff, setDropoff] = useState<LatLng | null>(null);
  const [selectedRouteId, setSelectedRouteId] = useState<string | null>(null);

  const setPassenger = useCallback((id: PassengerId) => setPassengerId(id), []);
  const setDropoffPoint = useCallback((point: LatLng | null) => setDropoff(point), []);
  const setRoute = useCallback((id: string | null) => setSelectedRouteId(id), []);

  const value = useMemo<SelectionState>(
    () => ({
      passengerId,
      setPassengerId: setPassenger,
      dropoff,
      setDropoff: setDropoffPoint,
      selectedRouteId,
      setSelectedRouteId: setRoute,
    }),
    [passengerId, dropoff, selectedRouteId, setPassenger, setDropoffPoint, setRoute],
  );

  return <SelectionContext.Provider value={value}>{children}</SelectionContext.Provider>;
}

export function useSelection(): SelectionState {
  const ctx = useContext(SelectionContext);
  if (!ctx) throw new Error("useSelection debe usarse dentro de <SelectionProvider>");
  return ctx;
}
