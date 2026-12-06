import "leaflet/dist/leaflet.css";
import L from "leaflet";
import { useEffect, useMemo } from "react";
import { CircleMarker, MapContainer, Polyline, TileLayer, Tooltip, useMap } from "react-leaflet";
import { formatDateTime } from "@/lib/format";
import type { ResponderLocationItem } from "@/types/api";

function FitTrail({ positions }: { positions: [number, number][] }) {
  const map = useMap();
  useEffect(() => {
    if (positions.length > 1) {
      map.fitBounds(L.latLngBounds(positions), { padding: [32, 32], maxZoom: 15 });
    } else if (positions[0]) {
      map.setView(positions[0], 14);
    }
  }, [map, positions]);
  return null;
}

/** Beacon trail: newest fix in crimson, older fixes blue waypoints, joined chronologically. */
export default function TrailMap({ points }: { points: ResponderLocationItem[] }) {
  // API returns newest first; the line should run oldest → newest.
  const chrono = useMemo(() => [...points].reverse(), [points]);
  const positions = useMemo<[number, number][]>(() => chrono.map((p) => [p.lat, p.lng]), [chrono]);
  const latest = points[0];
  if (!latest) return null;
  return (
    <MapContainer center={[latest.lat, latest.lng]} zoom={14} scrollWheelZoom={false} className="h-72 w-full rounded-md">
      <TileLayer
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
        url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
      />
      <Polyline positions={positions} pathOptions={{ color: "#ffffff", weight: 6, opacity: 0.85 }} />
      <Polyline positions={positions} pathOptions={{ color: "#0284c7", weight: 3.5, opacity: 0.9 }} />
      {chrono.slice(0, -1).map((p) => (
        <CircleMarker
          key={p.id}
          center={[p.lat, p.lng]}
          radius={4}
          pathOptions={{ color: "#ffffff", fillColor: "#0284c7", fillOpacity: 0.95, weight: 1.5 }}
        >
          <Tooltip>{formatDateTime(p.recorded_at)}</Tooltip>
        </CircleMarker>
      ))}
      <CircleMarker
        center={[latest.lat, latest.lng]}
        radius={9}
        pathOptions={{ color: "#ffffff", weight: 3, fillColor: "#cc2444", fillOpacity: 1 }}
      >
        <Tooltip permanent direction="top">
          Latest
        </Tooltip>
      </CircleMarker>
      <FitTrail positions={positions} />
    </MapContainer>
  );
}
