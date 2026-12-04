import "leaflet/dist/leaflet.css";
import type { GeoJsonObject } from "geojson";
import { useEffect } from "react";
import { CircleMarker, GeoJSON, MapContainer, TileLayer, useMap, useMapEvents } from "react-leaflet";
import type { BarangayGeo } from "@/types/api";

interface Props {
  center: [number, number];
  pin: [number, number] | null;
  barangays: BarangayGeo[];
  onPick: (lat: number, lng: number) => void;
  className?: string;
}

function ClickToPlace({ onPick }: { onPick: Props["onPick"] }) {
  useMapEvents({ click: (e) => onPick(e.latlng.lat, e.latlng.lng) });
  return null;
}

/** Keep a typed-in pin visible without re-centring on every map click. */
function KeepPinVisible({ pin }: { pin: [number, number] | null }) {
  const map = useMap();
  useEffect(() => {
    if (pin && !map.getBounds().contains(pin)) map.panTo(pin);
  }, [map, pin]);
  return null;
}

/** Click the map to drop the incident pin; barangay outlines show where it lands. */
export default function PinPickerMap({ center, pin, barangays, onPick, className }: Props) {
  return (
    <MapContainer center={pin ?? center} zoom={12} className={className ?? "h-80 w-full rounded-md lg:h-[28rem]"}>
      <TileLayer
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
        url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
      />
      {barangays.map(
        (b) =>
          b.geometry && (
            <GeoJSON
              key={b.id}
              data={b.geometry as GeoJsonObject}
              style={{ color: "#62666d", weight: 1, fillOpacity: 0.03 }}
            />
          ),
      )}
      <ClickToPlace onPick={onPick} />
      <KeepPinVisible pin={pin} />
      {pin && (
        <CircleMarker
          center={pin}
          radius={11}
          pathOptions={{ color: "#ffffff", weight: 3, fillColor: "#cc2444", fillOpacity: 1 }}
        />
      )}
    </MapContainer>
  );
}
