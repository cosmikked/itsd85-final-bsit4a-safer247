import "leaflet/dist/leaflet.css";
import L from "leaflet";
import type { GeoJsonObject } from "geojson";
import { Fragment, useEffect, useMemo, useRef } from "react";
import { Link } from "react-router-dom";
import { CircleMarker, GeoJSON, MapContainer, Marker, Polyline, Popup, TileLayer, Tooltip, useMap } from "react-leaflet";
import { StatusBadge } from "@/components/StatusBadge";
import { timeAgo } from "@/lib/format";
import type { BarangayGeo, IncidentReport, TrackedResponder, TrailPoint } from "@/types/api";

export interface MapResponder extends TrackedResponder {
  /** Trail already trimmed to the selected window (empty when trails are off). */
  trailInWindow: TrailPoint[];
}

export interface MapFocus {
  kind: "incident" | "responder";
  id: string;
  nonce: number;
}

interface Props {
  center: [number, number];
  barangays: BarangayGeo[];
  incidents: IncidentReport[];
  responders: MapResponder[];
  /** Changes when the view should re-fit (first load / filter change / "Fit to markers"). */
  fitSignal: string;
  focus: MapFocus | null;
}

type Registry = Map<string, L.Layer & { openPopup: () => unknown }>;

const FALLBACK_COLOR = "#64748B";

/** Dark teardrop pin; the tip sits exactly on the responder's position. No text, so pins never overlap labels. */
function responderIcon(r: TrackedResponder) {
  const fill = r.is_active ? "#1e2229" : "#62666d";
  return L.divIcon({
    className: "",
    iconSize: [28, 36],
    iconAnchor: [14, 36],
    popupAnchor: [0, -32],
    // Inline SVG/colours (not theme classes) so the pin stays dark and readable on any map tile.
    html: `<svg width="28" height="36" viewBox="0 0 28 36" aria-hidden="true" style="display:block;filter:drop-shadow(0 1px 2px rgba(0,0,0,.5))"><path d="M14 1C7 1 1.5 6.5 1.5 13.3 1.5 22 14 35 14 35S26.5 22 26.5 13.3C26.5 6.5 21 1 14 1Z" fill="${fill}" stroke="#ffffff" stroke-width="2"/><circle cx="14" cy="13.3" r="4.6" fill="#ffffff"/></svg>`,
  });
}

function MapController({
  fitSignal,
  center,
  points,
  focus,
  registry,
}: {
  fitSignal: string;
  center: [number, number];
  points: [number, number][];
  focus: MapFocus | null;
  registry: React.RefObject<Registry>;
}) {
  const map = useMap();
  const pointsRef = useRef(points);
  pointsRef.current = points;

  useEffect(() => {
    const pts = pointsRef.current;
    if (pts.length === 0) map.setView(center, 12);
    else map.fitBounds(L.latLngBounds(pts), { padding: [40, 40], maxZoom: 15 });
  }, [fitSignal, map, center]);

  useEffect(() => {
    if (!focus) return;
    const layer = registry.current.get(`${focus.kind}:${focus.id}`) as (L.Layer & { getLatLng?: () => L.LatLng }) | undefined;
    const ll = layer?.getLatLng?.();
    if (!layer || !ll) return;
    map.flyTo(ll, Math.max(map.getZoom(), 15), { duration: 0.6 });
    // Open after the fly animation (a `moveend` listener can miss when the map is already there).
    const id = window.setTimeout(() => (layer as unknown as { openPopup: () => void }).openPopup(), 700);
    return () => window.clearTimeout(id);
  }, [focus, map, registry]);

  return null;
}

export default function MapView({ center, barangays, incidents, responders, fitSignal, focus }: Props) {
  const registry = useRef<Registry>(new Map());
  const reg = (key: string) => (layer: (L.Layer & { openPopup: () => unknown }) | null) => {
    if (layer) registry.current.set(key, layer);
    else registry.current.delete(key);
  };

  const positioned = responders.filter((r) => r.latest_location);
  const points = useMemo<[number, number][]>(
    () => [
      ...incidents.map((i) => [i.lat as number, i.lng as number] as [number, number]),
      ...positioned.map((r) => [r.latest_location!.lat, r.latest_location!.lng] as [number, number]),
    ],
    // eslint-disable-next-line react-hooks/exhaustive-deps -- positioned derives from responders
    [incidents, responders],
  );

  const byId = new Map(positioned.map((r) => [r.id, r]));

  return (
    <MapContainer center={center} zoom={12} className="h-full min-h-[22rem] w-full rounded-lg">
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
              style={{ color: "#62666d", weight: 1, fillOpacity: 0.02 }}
              interactive={false}
            />
          ),
      )}

      {/* Dispatch links: dispatched incident → assigned responder (thick amber dashed line with white casing). */}
      {incidents.map((i) => {
        const r = i.status === "dispatched" && i.assigned_responder_id ? byId.get(i.assigned_responder_id) : undefined;
        if (!r?.latest_location) return null;
        const linkPositions: [number, number][] = [
          [i.lat as number, i.lng as number],
          [r.latest_location.lat, r.latest_location.lng],
        ];
        return (
          <Fragment key={`link-${i.id}`}>
            <Polyline
              positions={linkPositions}
              pathOptions={{ color: "#ffffff", weight: 6.5, dashArray: "10 8", opacity: 0.85, lineCap: "round" }}
              interactive={false}
            />
            <Polyline
              positions={linkPositions}
              pathOptions={{ color: "#d97706", weight: 4, dashArray: "10 8", opacity: 0.95, lineCap: "round" }}
              interactive={false}
            />
          </Fragment>
        );
      })}

      {responders.map(
        (r) =>
          r.trailInWindow.length > 1 && (
            <Fragment key={`trail-${r.id}`}>
              {/* White casing + high-contrast blue breadcrumb line so trails stand out over OSM roads. */}
              <Polyline
                positions={r.trailInWindow.map((p) => [p.lat, p.lng] as [number, number])}
                pathOptions={{ color: "#ffffff", weight: 6, opacity: 0.85, lineCap: "round", lineJoin: "round" }}
                interactive={false}
              />
              <Polyline
                positions={r.trailInWindow.map((p) => [p.lat, p.lng] as [number, number])}
                pathOptions={{ color: "#0284c7", weight: 3.5, opacity: 0.9, lineCap: "round", lineJoin: "round" }}
                interactive={false}
              />
              {r.trailInWindow.slice(0, -1).map((p, idx) => (
                <CircleMarker
                  key={`trail-pt-${r.id}-${idx}`}
                  center={[p.lat, p.lng]}
                  radius={4}
                  pathOptions={{ color: "#ffffff", weight: 1.5, fillColor: "#0284c7", fillOpacity: 0.95 }}
                >
                  <Tooltip direction="top" offset={[0, -6]}>
                    <span className="tabular font-medium">{r.call_sign}</span>
                    <span className="text-muted-foreground">
                      {" · "}
                      {timeAgo(p.recorded_at)}
                      {p.barangay_name ? ` · ${p.barangay_name}` : ""}
                    </span>
                  </Tooltip>
                </CircleMarker>
              ))}
            </Fragment>
          ),
      )}

      {incidents.map((i) => {
        const color = i.incident_type_color ?? FALLBACK_COLOR;
        const closed = i.status === "resolved" || i.status === "dismissed";
        const pos: [number, number] = [i.lat as number, i.lng as number];
        return (
          <Fragment key={i.id}>
            {i.status === "dispatched" && (
              <CircleMarker
                center={pos}
                radius={15}
                interactive={false}
                pathOptions={{ color, weight: 2, fillOpacity: 0 }}
              />
            )}
            <CircleMarker
              ref={reg(`incident:${i.id}`)}
              center={pos}
              radius={9}
              pathOptions={{
                color: closed ? "#62666d" : "#1e2229",
                weight: 2,
                fillColor: color,
                fillOpacity: closed ? 0.35 : 1,
                opacity: closed ? 0.5 : 1,
              }}
            >
              <Popup>
                <div className="flex min-w-44 flex-col gap-1">
                  <Link to={`/incidents/${i.id}`} className="tabular font-semibold text-primary hover:underline">
                    {i.report_code}
                  </Link>
                  <span>{i.incident_type_name ?? `Unlisted: ${i.raw_incident_type_name ?? "Unknown"}`}</span>
                  <span>
                    <StatusBadge status={i.status} />
                  </span>
                  <span className="text-xs text-muted-foreground">
                    {i.barangay_name ?? "No barangay"} · {timeAgo(i.reported_at)}
                    {i.assigned_responder_call_sign ? ` · ${i.assigned_responder_call_sign}` : ""}
                  </span>
                  <Link to={`/incidents/${i.id}`} className="text-xs font-medium text-primary hover:underline">
                    Open Incident
                  </Link>
                </div>
              </Popup>
            </CircleMarker>
          </Fragment>
        );
      })}

      {positioned.map((r) => (
        <Marker
          key={r.id}
          ref={reg(`responder:${r.id}`)}
          position={[r.latest_location!.lat, r.latest_location!.lng]}
          icon={responderIcon(r)}
          riseOnHover
          title={r.call_sign}
        >
          <Tooltip direction="top" offset={[0, -34]}>
            <span className="tabular font-semibold">{r.call_sign}</span>
          </Tooltip>
          <Popup>
            <div className="flex min-w-40 flex-col gap-1">
              <Link to={`/responders/${r.id}`} className="tabular font-semibold text-primary hover:underline">
                {r.call_sign}
              </Link>
              <span>
                {r.display_name ? `${r.display_name} · ` : ""}
                {r.team_type}
              </span>
              <span className="tabular text-xs text-muted-foreground">
                Last seen {r.last_seen_at ? timeAgo(r.last_seen_at) : "never"}
                {r.is_active ? "" : " · inactive"}
              </span>
              <Link to={`/responders/${r.id}`} className="text-xs font-medium text-primary hover:underline">
                Open Responder
              </Link>
            </div>
          </Popup>
        </Marker>
      ))}

      <MapController fitSignal={fitSignal} center={center} points={points} focus={focus} registry={registry} />
    </MapContainer>
  );
}
