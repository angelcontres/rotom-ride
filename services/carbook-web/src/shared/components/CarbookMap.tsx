import { useEffect, useRef } from "react";
import L from "leaflet";
import "leaflet/dist/leaflet.css";
import { MAP_CENTER, MAP_ZOOM } from "../api/types";
import styles from "./CarbookMap.module.css";

/**
 * Componente de mapa encapsulado (skill react-frontend §2): Leaflet + tiles
 * OpenStreetMap sin API key, oscurecidos por filtro CSS sobre el tile pane
 * (ver CarbookMap.module.css) para conservar la estética cabina oscura.
 * CARTO (`basemaps.cartocdn.com/dark_all`) ya no sirve como antes: responde
 * HTTP 200 con una imagen placeholder con la marca de agua "API KEY REQUIRED"
 * (verificado 2026-12-08), así que sin una api key de CARTO el mapa se veía gris.
 * Las páginas solo declaran marcadores/polilíneas y el handler de clic; nada de
 * lógica de Leaflet fuera de aquí.
 */
export interface MapMarker {
  id: string;
  lat: number;
  lng: number;
  label?: string;
  tone?: "green" | "red" | "amber";
}

export interface MapPolyline {
  id: string;
  points: Array<[number, number]>;
  color: string;
  dashArray?: string;
  weight?: number;
}

interface CarbookMapProps {
  markers?: MapMarker[];
  polylines?: MapPolyline[];
  onMapClick?: (lat: number, lng: number) => void;
  center?: [number, number];
  ariaLabel: string;
}

const TILE_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png";

export function CarbookMap({ markers = [], polylines = [], onMapClick, center, ariaLabel }: CarbookMapProps) {
  const containerRef = useRef<HTMLDivElement>(null);
  const mapRef = useRef<L.Map | null>(null);
  const layerRef = useRef<L.LayerGroup | null>(null);
  const clickRef = useRef(onMapClick);
  clickRef.current = onMapClick;
  const centerRef = useRef(center);
  centerRef.current = center;

  useEffect(() => {
    if (!containerRef.current || mapRef.current) return;
    const map = L.map(containerRef.current, { zoomControl: true }).setView(
      centerRef.current ?? MAP_CENTER,
      MAP_ZOOM,
    );
    L.tileLayer(TILE_URL, {
      attribution: "© OpenStreetMap contributors",
      maxZoom: 19,
    }).addTo(map);
    layerRef.current = L.layerGroup().addTo(map);
    map.on("click", (event: L.LeafletMouseEvent) => {
      clickRef.current?.(event.latlng.lat, event.latlng.lng);
    });
    mapRef.current = map;
    return () => {
      map.remove();
      mapRef.current = null;
      layerRef.current = null;
    };
  }, []);

  useEffect(() => {
    const group = layerRef.current;
    if (!mapRef.current || !group) return;
    group.clearLayers();

    for (const line of polylines) {
      if (line.points.length < 2) continue;
      L.polyline(line.points, {
        color: line.color,
        weight: line.weight ?? 4,
        opacity: 0.9,
        dashArray: line.dashArray,
      }).addTo(group);
    }

    for (const marker of markers) {
      const toneClass =
        marker.tone === "red" ? styles.markerRed : marker.tone === "amber" ? styles.markerAmber : "";
      const icon = L.divIcon({
        className: "",
        html: `<div class="${styles.markerDot} ${toneClass}"></div>`,
        iconSize: [14, 14],
        iconAnchor: [7, 7],
      });
      const leafletMarker = L.marker([marker.lat, marker.lng], { icon }).addTo(group);
      if (marker.label) leafletMarker.bindPopup(marker.label);
    }

    if (center) mapRef.current.setView(center, mapRef.current.getZoom(), { animate: false });
    // `center` se aplica en cada render solo si el padre lo pasa explícitamente.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [markers, polylines]);

  return (
    <div className={styles.wrap}>
      <div
        ref={containerRef}
        className={styles.map}
        role="application"
        aria-label={ariaLabel}
      />
    </div>
  );
}
