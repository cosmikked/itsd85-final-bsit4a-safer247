import "leaflet/dist/leaflet.css";
import { CircleMarker, MapContainer, Polyline, TileLayer, Tooltip } from "react-leaflet";
import { formatDateTime } from "@/lib/format";
import type { ResponderLocationItem } from "@/types/api";

/** Beacon trail: newest fix in crimson, older fixes small and grey, joined chronologically. */
export default function TrailMap({ points }: { points: ResponderLocationItem[] }) {
  // API returns newest first; the line should run oldest → newest.
  const chrono = [...points].reverse();
  const latest = points[0];
  if (!latest) return null;
  return (
    <MapContainer center={[latest.lat, latest.lng]} zoom={14} scrollWheelZoom={false} className="h-72 w-full rounded-md">
      <TileLayer
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
        url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
      />
      <Polyline positions={chrono.map((p) => [p.lat, p.lng] as [number, number])} pathOptions={{ color: "#62666d", weight: 2 }} />
      {chrono.slice(0, -1).map((p) => (
        <CircleMarker
          key={p.id}
          center={[p.lat, p.lng]}
          radius={3}
          pathOptions={{ color: "#62666d", fillColor: "#62666d", fillOpacity: 1, weight: 1 }}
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
    </MapContainer>
  );
}
