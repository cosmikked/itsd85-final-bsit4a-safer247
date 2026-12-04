import "leaflet/dist/leaflet.css";
import { CircleMarker, MapContainer, TileLayer, Tooltip } from "react-leaflet";
import type { NearestResponder } from "@/types/api";

interface Props {
  lat: number;
  lng: number;
  responders: NearestResponder[];
  selectedId: string | null;
}

/** Incident pin + nearest responders. CircleMarkers avoid Leaflet's bundled-icon path issues in Vite. */
export default function IncidentMiniMap({ lat, lng, responders, selectedId }: Props) {
  return (
    <MapContainer center={[lat, lng]} zoom={13} scrollWheelZoom={false} className="h-64 w-full rounded-md">
      <TileLayer
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
        url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
      />
      {responders.map((r) => (
        <CircleMarker
          key={r.responder_id}
          center={[r.lat, r.lng]}
          radius={r.responder_id === selectedId ? 9 : 6}
          pathOptions={{
            color: "#1e2229",
            weight: r.responder_id === selectedId ? 3 : 1,
            fillColor: "#3fa16e",
            fillOpacity: 0.9,
          }}
        >
          <Tooltip>{r.call_sign}</Tooltip>
        </CircleMarker>
      ))}
      <CircleMarker
        center={[lat, lng]}
        radius={11}
        pathOptions={{ color: "#ffffff", weight: 3, fillColor: "#cc2444", fillOpacity: 1 }}
      >
        <Tooltip permanent direction="top">
          Incident
        </Tooltip>
      </CircleMarker>
    </MapContainer>
  );
}
