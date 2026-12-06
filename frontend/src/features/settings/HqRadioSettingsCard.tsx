import { lazy, Suspense, useMemo, useState, type FormEvent } from "react";
import { Lock, MapPin, RotateCcw } from "lucide-react";
import { toast } from "sonner";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Skeleton } from "@/components/ui/skeleton";
import { useApi } from "@/hooks/use-api";
import { api, ApiClientError } from "@/lib/api";
import { pointInGeometry } from "@/lib/geo";
import type { AppSettings, BarangayGeo } from "@/types/api";

const PinPickerMap = lazy(() => import("@/features/incidents/form/PinPickerMap"));

const DEFAULT_HQ_LAT = 7.9186;
const DEFAULT_HQ_LNG = 125.3286;
const DEFAULT_TX_DELAY_MS = 600;
const TX_DELAY_MIN = 100;
const TX_DELAY_MAX = 2000;

type FieldErrors = Partial<Record<"hq_latitude" | "hq_longitude" | "tx_delay_ms" | "form", string>>;

function parseCoord(raw: string, min: number, max: number): number | null {
  const trimmed = raw.trim();
  if (!trimmed) return null;
  const n = Number(trimmed);
  return Number.isFinite(n) && n >= min && n <= max ? n : null;
}

function parseTxDelay(raw: string): number | null {
  const trimmed = raw.trim();
  if (!trimmed) return null;
  const n = Number(trimmed);
  return Number.isInteger(n) && n >= TX_DELAY_MIN && n <= TX_DELAY_MAX ? n : null;
}

function serverErrors(err: unknown): FieldErrors {
  if (!(err instanceof ApiClientError)) return { form: "Could not reach the server. Try again." };
  const out: FieldErrors = { form: err.message };
  if (Array.isArray(err.details)) {
    for (const d of err.details as { field?: string; message?: string }[]) {
      const key = d.field?.split(".").pop();
      if (!d.message) continue;
      if (key === "hq_latitude") out.hq_latitude = d.message;
      else if (key === "hq_longitude") out.hq_longitude = d.message;
      else if (key === "tx_delay_ms") out.tx_delay_ms = d.message;
    }
  }
  return out;
}

interface FormProps {
  initial: AppSettings;
  barangays: BarangayGeo[];
  onSaved: (updated: AppSettings) => void;
}

function AdminSettingsForm({ initial, barangays, onSaved }: FormProps) {
  const [lat, setLat] = useState(String(initial.hq_latitude));
  const [lng, setLng] = useState(String(initial.hq_longitude));
  const [txDelay, setTxDelay] = useState(String(initial.tx_delay_ms));
  const [errors, setErrors] = useState<FieldErrors>({});
  const [pending, setPending] = useState(false);

  const latN = parseCoord(lat, -90, 90);
  const lngN = parseCoord(lng, -180, 180);
  const txDelayN = parseTxDelay(txDelay);

  const pin = useMemo<[number, number] | null>(
    () => (latN !== null && lngN !== null ? [latN, lngN] : null),
    [latN, lngN],
  );

  const barangayPreview = useMemo(() => {
    if (!pin || barangays.length === 0) return null;
    const hit = barangays.find((b) => b.geometry && pointInGeometry(pin[1], pin[0], b.geometry));
    return hit ? hit.name : "Outside the 24 San Fernando barangays";
  }, [pin, barangays]);

  const dirty =
    lat.trim() !== String(initial.hq_latitude) ||
    lng.trim() !== String(initial.hq_longitude) ||
    txDelay.trim() !== String(initial.tx_delay_ms);

  const isAtDefault =
    latN === DEFAULT_HQ_LAT && lngN === DEFAULT_HQ_LNG && txDelayN === DEFAULT_TX_DELAY_MS;

  function handlePick(pickedLat: number, pickedLng: number) {
    setLat(pickedLat.toFixed(5));
    setLng(pickedLng.toFixed(5));
    setErrors((prev) => ({ ...prev, hq_latitude: undefined, hq_longitude: undefined, form: undefined }));
  }

  function handleDiscard() {
    setLat(String(initial.hq_latitude));
    setLng(String(initial.hq_longitude));
    setTxDelay(String(initial.tx_delay_ms));
    setErrors({});
  }

  function handleResetDefault() {
    setLat(String(DEFAULT_HQ_LAT));
    setLng(String(DEFAULT_HQ_LNG));
    setTxDelay(String(DEFAULT_TX_DELAY_MS));
    setErrors({});
  }

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    const next: FieldErrors = {};
    if (latN === null) next.hq_latitude = "Enter a valid latitude between -90 and 90.";
    if (lngN === null) next.hq_longitude = "Enter a valid longitude between -180 and 180.";
    if (txDelayN === null) next.tx_delay_ms = `Enter a whole number between ${TX_DELAY_MIN} and ${TX_DELAY_MAX} ms.`;
    if (Object.keys(next).length > 0) {
      setErrors(next);
      return;
    }

    setErrors({});
    setPending(true);
    try {
      const updated = await api.patch<AppSettings>("/settings", {
        hq_latitude: latN,
        hq_longitude: lngN,
        tx_delay_ms: txDelayN,
      });
      onSaved(updated);
      toast.success("HQ & radio settings saved.");
    } catch (err) {
      setErrors(serverErrors(err));
    } finally {
      setPending(false);
    }
  }

  return (
    <form onSubmit={handleSubmit} className="flex flex-col gap-5" noValidate>
      {errors.form && (
        <div role="alert" className="rounded-md border border-destructive/40 bg-destructive/10 px-3 py-2 text-sm text-destructive">
          {errors.form}
        </div>
      )}

      <div className="flex flex-col gap-3">
        <div>
          <h3 className="text-sm font-medium">Command Center (HQ) Coordinates</h3>
          <p className="text-xs text-muted-foreground">
            Default map center and HQ broadcast origin. Click the map or enter coordinates directly.
          </p>
        </div>

        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="hq-latitude">HQ Latitude</Label>
            <Input
              id="hq-latitude"
              type="text"
              inputMode="decimal"
              className="tabular"
              value={lat}
              aria-invalid={Boolean(errors.hq_latitude)}
              onChange={(e) => {
                setLat(e.target.value);
                if (errors.hq_latitude) setErrors((prev) => ({ ...prev, hq_latitude: undefined }));
              }}
            />
            {errors.hq_latitude && <p className="text-xs text-destructive">{errors.hq_latitude}</p>}
          </div>

          <div className="flex flex-col gap-1.5">
            <Label htmlFor="hq-longitude">HQ Longitude</Label>
            <Input
              id="hq-longitude"
              type="text"
              inputMode="decimal"
              className="tabular"
              value={lng}
              aria-invalid={Boolean(errors.hq_longitude)}
              onChange={(e) => {
                setLng(e.target.value);
                if (errors.hq_longitude) setErrors((prev) => ({ ...prev, hq_longitude: undefined }));
              }}
            />
            {errors.hq_longitude && <p className="text-xs text-destructive">{errors.hq_longitude}</p>}
          </div>
        </div>

        {barangayPreview && (
          <p className="flex items-center gap-1.5 text-xs text-muted-foreground">
            <MapPin className="size-3.5 shrink-0" aria-hidden />
            <span>Barangay: {barangayPreview}</span>
          </p>
        )}

        <Suspense fallback={<Skeleton className="h-64 w-full rounded-md" />}>
          <PinPickerMap
            center={[initial.hq_latitude, initial.hq_longitude]}
            pin={pin}
            barangays={barangays}
            onPick={handlePick}
            className="h-64 w-full rounded-md border"
          />
        </Suspense>
      </div>

      <div className="grid grid-cols-1 gap-4 border-t pt-4 sm:grid-cols-2">
        <div className="flex flex-col gap-1.5">
          <Label htmlFor="tx-delay-ms">Web TX Delay (ms)</Label>
          <Input
            id="tx-delay-ms"
            type="number"
            min={TX_DELAY_MIN}
            max={TX_DELAY_MAX}
            step={50}
            className="tabular"
            value={txDelay}
            aria-invalid={Boolean(errors.tx_delay_ms)}
            onChange={(e) => {
              setTxDelay(e.target.value);
              if (errors.tx_delay_ms) setErrors((prev) => ({ ...prev, tx_delay_ms: undefined }));
            }}
          />
          {errors.tx_delay_ms ? (
            <p className="text-xs text-destructive">{errors.tx_delay_ms}</p>
          ) : (
            <p className="text-xs text-muted-foreground">
              AFSK preamble ({TX_DELAY_MIN}–{TX_DELAY_MAX} ms) so handheld VOX/PTT keys up cleanly.
            </p>
          )}
        </div>

        <div className="flex flex-col gap-1.5">
          <span className="flex items-center gap-1.5 text-sm font-medium">
            RF Network Source
            <Lock className="size-3.5 text-muted-foreground" aria-hidden />
          </span>
          <div className="flex h-9 items-center">
            <Badge variant="secondary" className="tabular font-mono text-xs">
              {initial.rf_network_source}
            </Badge>
          </div>
          <p className="text-xs text-muted-foreground">
            Fixed AX.25 network ID shared with the Android responder app. Cannot be changed.
          </p>
        </div>
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2 border-t pt-4">
        <Button type="button" variant="outline" size="sm" onClick={handleResetDefault} disabled={pending || isAtDefault}>
          <RotateCcw className="size-3.5" />
          Reset to Default
        </Button>

        <div className="flex flex-wrap items-center gap-2">
          <Button type="button" variant="ghost" onClick={handleDiscard} disabled={pending || !dirty}>
            Discard
          </Button>
          <Button type="submit" disabled={pending || !dirty}>
            {pending ? "Saving…" : "Save Settings"}
          </Button>
        </div>
      </div>
    </form>
  );
}

function ReadOnlySettings({ data }: { data: AppSettings }) {
  return (
    <div className="flex flex-col gap-3">
      <dl className="grid grid-cols-[10rem_1fr] gap-y-2 text-sm">
        <dt className="text-muted-foreground">HQ Latitude</dt>
        <dd className="tabular">{data.hq_latitude}</dd>

        <dt className="text-muted-foreground">HQ Longitude</dt>
        <dd className="tabular">{data.hq_longitude}</dd>

        <dt className="text-muted-foreground">Web TX Delay</dt>
        <dd className="tabular">{data.tx_delay_ms} ms</dd>

        <dt className="text-muted-foreground">RF Network Source</dt>
        <dd>
          <Badge variant="secondary" className="tabular font-mono text-xs">
            {data.rf_network_source}
          </Badge>
        </dd>
      </dl>
      <p className="text-xs text-muted-foreground">
        Only administrators can modify HQ coordinates and radio TX delay settings.
      </p>
    </div>
  );
}

export function HqRadioSettingsCard({ isAdmin }: { isAdmin: boolean }) {
  const settings = useApi<AppSettings>("/settings");
  const barangays = useApi<{ data: BarangayGeo[] }>(isAdmin ? "/barangays?limit=100&include_geometry=true" : null);
  const [savedOverride, setSavedOverride] = useState<AppSettings | null>(null);

  const current = savedOverride ?? settings.data;

  return (
    <Card aria-busy={settings.loading}>
      <CardHeader>
        <CardTitle>HQ &amp; Radio Settings</CardTitle>
        <CardDescription>
          {isAdmin
            ? "Configure San Fernando MDRRMO HQ coordinates and outgoing radio AFSK timing."
            : "Current Command Center HQ coordinates and radio network configuration."}
        </CardDescription>
      </CardHeader>
      <CardContent>
        {settings.error ? (
          <div role="alert" className="flex flex-wrap items-center justify-between gap-2 text-sm text-destructive">
            Could not load settings: {settings.error.message}
            <Button size="sm" variant="outline" onClick={settings.reload}>
              Retry
            </Button>
          </div>
        ) : settings.loading || !current ? (
          <div className="flex flex-col gap-3">
            <Skeleton className="h-9 w-full" />
            <Skeleton className="h-9 w-full" />
            {isAdmin && <Skeleton className="h-64 w-full rounded-md" />}
          </div>
        ) : isAdmin ? (
          <AdminSettingsForm
            key={`${current.hq_latitude}|${current.hq_longitude}|${current.tx_delay_ms}`}
            initial={current}
            barangays={barangays.data?.data ?? []}
            onSaved={setSavedOverride}
          />
        ) : (
          <ReadOnlySettings data={current} />
        )}
      </CardContent>
    </Card>
  );
}
