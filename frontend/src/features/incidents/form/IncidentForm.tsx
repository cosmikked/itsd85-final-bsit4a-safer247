import { lazy, Suspense, useMemo, useState, type FormEvent } from "react";
import { Link, useNavigate } from "react-router-dom";
import { MapPin } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { Textarea } from "@/components/ui/textarea";
import { useApi } from "@/hooks/use-api";
import { useList } from "@/hooks/use-list";
import { api, ApiClientError } from "@/lib/api";
import { pointInGeometry } from "@/lib/geo";
import type { AppSettings, BarangayGeo, IncidentDetail, IncidentType } from "@/types/api";

const PinPickerMap = lazy(() => import("@/features/incidents/form/PinPickerMap"));

const FALLBACK_CENTER: [number, number] = [7.9186, 125.3286]; // San Fernando, Bukidnon
const DETAILS_MAX = 2000;
const LOCATION_MAX = 240;

type Errors = Partial<Record<"type" | "details" | "location" | "lat" | "lng" | "form", string>>;

/** Map FastAPI `{field, message}` details onto form fields. */
function serverErrors(err: unknown): Errors {
  if (!(err instanceof ApiClientError)) return { form: "Could not reach the server. Try again." };
  const out: Errors = { form: err.message };
  if (Array.isArray(err.details)) {
    for (const d of err.details as { field?: string; message?: string }[]) {
      const key = d.field?.split(".").pop();
      if (!d.message) continue;
      if (key === "details") out.details = d.message;
      else if (key === "incident_type_id") out.type = d.message;
      else if (key === "location_description") out.location = d.message;
      else if (key === "lat") out.lat = d.message;
      else if (key === "lng") out.lng = d.message;
    }
  }
  return out;
}

function parseCoord(value: string, min: number, max: number): number | null | "invalid" {
  const t = value.trim();
  if (!t) return null;
  const n = Number(t);
  return Number.isFinite(n) && n >= min && n <= max ? n : "invalid";
}

export function IncidentForm({ initial }: { initial?: IncidentDetail }) {
  const editing = initial !== undefined;
  const navigate = useNavigate();

  const types = useList<IncidentType>("/incident-types", { limit: 100 });
  const barangays = useApi<{ data: BarangayGeo[] }>("/barangays?limit=100&include_geometry=true");
  const settings = useApi<AppSettings>("/settings");

  const [typeId, setTypeId] = useState(initial?.incident_type_id ? String(initial.incident_type_id) : "");
  const [details, setDetails] = useState(initial?.details ?? "");
  const [locDesc, setLocDesc] = useState(initial?.location_description ?? "");
  const [lat, setLat] = useState(initial?.lat != null ? String(initial.lat) : "");
  const [lng, setLng] = useState(initial?.lng != null ? String(initial.lng) : "");
  const [errors, setErrors] = useState<Errors>({});
  const [pending, setPending] = useState(false);

  const latN = parseCoord(lat, -90, 90);
  const lngN = parseCoord(lng, -180, 180);
  const pin = useMemo<[number, number] | null>(
    () => (typeof latN === "number" && typeof lngN === "number" ? [latN, lngN] : null),
    [latN, lngN],
  );

  // Live barangay preview from the polygons; the server re-resolves with PostGIS on save.
  const barangayPreview = useMemo(() => {
    if (!pin) return null;
    const list = barangays.data?.data ?? [];
    const hit = list.find((b) => b.geometry && pointInGeometry(pin[1], pin[0], b.geometry));
    return hit ? hit.name : "Outside the 24 San Fernando barangays";
  }, [pin, barangays.data]);

  const hq: [number, number] | null = settings.data ? [settings.data.hq_latitude, settings.data.hq_longitude] : null;
  const typeItems = [
    { value: "", label: "Choose type…" },
    ...(types.data?.data ?? []).map((t) => ({ value: String(t.id), label: t.name })),
  ];

  function setPin(la: number, ln: number) {
    setLat(la.toFixed(6));
    setLng(ln.toFixed(6));
  }

  async function onSubmit(e: FormEvent) {
    e.preventDefault();
    const errs: Errors = {};
    if (!editing && !typeId) errs.type = "Choose an incident type.";
    if (!details.trim()) errs.details = "Describe the incident.";
    if (latN === "invalid") errs.lat = "Latitude must be between -90 and 90.";
    if (lngN === "invalid") errs.lng = "Longitude must be between -180 and 180.";
    if ((latN === null) !== (lngN === null) && !errs.lat && !errs.lng) {
      errs[latN === null ? "lat" : "lng"] = "Enter both latitude and longitude, or neither.";
    }
    setErrors(errs);
    if (Object.keys(errs).length) return;

    setPending(true);
    try {
      const body: Record<string, unknown> = {
        details: details.trim(),
        location_description: locDesc.trim() || null,
      };
      if (typeId) body.incident_type_id = Number(typeId);
      if (pin) {
        body.lat = pin[0];
        body.lng = pin[1];
      }
      const saved = editing
        ? await api.patch<IncidentDetail>(`/incident-reports/${initial.id}`, body)
        : await api.post<IncidentDetail>("/incident-reports", body);
      navigate(`/incidents/${saved.id}`);
    } catch (err) {
      setErrors(serverErrors(err));
    } finally {
      setPending(false);
    }
  }

  return (
    <form onSubmit={onSubmit} noValidate className="grid gap-4 lg:grid-cols-2">
      <Card>
        <CardHeader>
          <CardTitle>Incident Details</CardTitle>
          <CardDescription>Fields marked * are required.</CardDescription>
        </CardHeader>
        <CardContent className="flex flex-col gap-4">
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="f-type">Incident Type{editing ? "" : " *"}</Label>
            <Select items={typeItems} value={typeId} onValueChange={(v) => setTypeId(v ? String(v) : "")}>
              <SelectTrigger
                id="f-type"
                className="w-full"
                aria-invalid={errors.type ? true : undefined}
                aria-describedby={errors.type ? "f-type-err" : undefined}
              >
                <SelectValue />
              </SelectTrigger>
              <SelectContent>
                {(types.data?.data ?? []).map((t) => (
                  <SelectItem key={t.id} value={String(t.id)}>
                    <span aria-hidden className="size-2 rounded-full" style={{ backgroundColor: t.color_hex }} />
                    {t.name}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
            {errors.type && (
              <p id="f-type-err" className="text-xs text-destructive">
                {errors.type}
              </p>
            )}
          </div>

          <div className="flex flex-col gap-1.5">
            <Label htmlFor="f-details">Details *</Label>
            <Textarea
              id="f-details"
              rows={5}
              maxLength={DETAILS_MAX}
              value={details}
              onChange={(e) => setDetails(e.target.value)}
              aria-invalid={errors.details ? true : undefined}
              aria-describedby={errors.details ? "f-details-err" : "f-details-count"}
            />
            <div className="flex justify-between text-xs">
              {errors.details ? (
                <p id="f-details-err" className="text-destructive">
                  {errors.details}
                </p>
              ) : (
                <span />
              )}
              <span id="f-details-count" className="tabular text-muted-foreground">
                {details.length}/{DETAILS_MAX}
              </span>
            </div>
          </div>

          <div className="flex flex-col gap-1.5">
            <Label htmlFor="f-loc">Location Description</Label>
            <Input
              id="f-loc"
              maxLength={LOCATION_MAX}
              value={locDesc}
              onChange={(e) => setLocDesc(e.target.value)}
              placeholder="Landmark, purok, road name"
              aria-invalid={errors.location ? true : undefined}
            />
            {errors.location && <p className="text-xs text-destructive">{errors.location}</p>}
          </div>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Location Pin</CardTitle>
          <CardDescription>
            Click the map, or type coordinates. {editing ? "A saved pin can be moved but not removed." : "Optional."}
          </CardDescription>
        </CardHeader>
        <CardContent className="flex flex-col gap-3">
          <Suspense fallback={<Skeleton className="h-80" />}>
            <PinPickerMap
              center={hq ?? FALLBACK_CENTER}
              pin={pin}
              barangays={barangays.data?.data ?? []}
              onPick={setPin}
            />
          </Suspense>

          <div className="grid grid-cols-2 gap-3">
            <div className="flex flex-col gap-1.5">
              <Label htmlFor="f-lat">Latitude</Label>
              <Input
                id="f-lat"
                inputMode="decimal"
                className="tabular"
                value={lat}
                onChange={(e) => setLat(e.target.value)}
                aria-invalid={errors.lat ? true : undefined}
                aria-describedby={errors.lat ? "f-lat-err" : undefined}
              />
              {errors.lat && (
                <p id="f-lat-err" className="text-xs text-destructive">
                  {errors.lat}
                </p>
              )}
            </div>
            <div className="flex flex-col gap-1.5">
              <Label htmlFor="f-lng">Longitude</Label>
              <Input
                id="f-lng"
                inputMode="decimal"
                className="tabular"
                value={lng}
                onChange={(e) => setLng(e.target.value)}
                aria-invalid={errors.lng ? true : undefined}
                aria-describedby={errors.lng ? "f-lng-err" : undefined}
              />
              {errors.lng && (
                <p id="f-lng-err" className="text-xs text-destructive">
                  {errors.lng}
                </p>
              )}
            </div>
          </div>

          <div className="flex flex-wrap items-center justify-between gap-2">
            <p className="flex items-center gap-1.5 text-sm" aria-live="polite">
              <MapPin aria-hidden className="size-4 text-muted-foreground" />
              {pin ? (
                <>
                  <span className="text-muted-foreground">Barangay:</span>{" "}
                  <span className="font-medium">{barangayPreview ?? "Checking…"}</span>
                </>
              ) : (
                <span className="text-muted-foreground">No pin set</span>
              )}
            </p>
            <div className="flex gap-2">
              {hq && (
                <Button type="button" variant="outline" size="sm" onClick={() => setPin(hq[0], hq[1])}>
                  Use HQ Location
                </Button>
              )}
              {!editing && pin && (
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  onClick={() => {
                    setLat("");
                    setLng("");
                  }}
                >
                  Clear Pin
                </Button>
              )}
            </div>
          </div>
        </CardContent>
      </Card>

      <div className="flex flex-col gap-3 lg:col-span-2" aria-live="polite">
        {errors.form && (
          <p role="alert" className="rounded-md bg-danger-soft px-3 py-2 text-xs text-on-danger-soft">
            {errors.form}
          </p>
        )}
        <div className="flex gap-2">
          <Button type="submit" disabled={pending}>
            {pending ? "Saving…" : editing ? "Save Changes" : "Create Incident"}
          </Button>
          <Button
            type="button"
            variant="ghost"
            render={<Link to={editing ? `/incidents/${initial.id}` : "/incidents"} />}
          >
            Cancel
          </Button>
        </div>
      </div>
    </form>
  );
}
