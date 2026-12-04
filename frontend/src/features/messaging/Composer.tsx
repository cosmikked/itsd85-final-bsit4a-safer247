import { lazy, Suspense, useMemo, useState, type FormEvent } from "react";
import { Send } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Label } from "@/components/ui/label";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { Textarea } from "@/components/ui/textarea";
import { useApi } from "@/hooks/use-api";
import { useList } from "@/hooks/use-list";
import type { SendPayload } from "@/features/messaging/useTransmit";
import type { AdvisoryTemplate, AppSettings } from "@/types/api";

const PinPickerMap = lazy(() => import("@/features/incidents/form/PinPickerMap"));
const MAX = 175; // [QM] body budget
const FALLBACK_CENTER: [number, number] = [7.9186, 125.3286];

type GpsMode = "hq" | "pin" | "none";

function validate(body: string): string | null {
  if (!body.trim()) return "Write a message to broadcast.";
  if (/[^\x20-\x7E]/.test(body)) return "Use plain letters, numbers and punctuation only (no emoji or accented characters).";
  return null;
}

interface Props {
  busy: boolean;
  onSend: (p: SendPayload) => Promise<boolean>;
}

export function Composer({ busy, onSend }: Props) {
  const [body, setBody] = useState("");
  const [mode, setMode] = useState<GpsMode>("hq");
  const [pin, setPin] = useState<[number, number] | null>(null);
  const [touched, setTouched] = useState(false);

  const templates = useList<AdvisoryTemplate>("/advisory-templates", { limit: 100 });
  const settings = useApi<AppSettings>("/settings");
  const hq: [number, number] | null = settings.data ? [settings.data.hq_latitude, settings.data.hq_longitude] : null;

  const templateItems = useMemo(
    () => [
      { value: "", label: "Insert a template…" },
      ...(templates.data?.data ?? []).map((t) => ({ value: t.id, label: `${t.category} · ${t.title}` })),
    ],
    [templates.data],
  );

  const error = touched ? validate(body) : null;
  const pinMissing = mode === "pin" && pin === null;
  const left = MAX - body.length;

  async function submit(e: FormEvent) {
    e.preventDefault();
    setTouched(true);
    if (validate(body) || pinMissing) return;
    const payload: SendPayload =
      mode === "none"
        ? { body: body.trim(), use_gps: false }
        : mode === "pin" && pin
          ? { body: body.trim(), use_gps: true, lat: pin[0], lng: pin[1] }
          : { body: body.trim(), use_gps: true }; // server fills in HQ coordinates
    if (await onSend(payload)) {
      setBody("");
      setTouched(false);
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Broadcast Message</CardTitle>
        <CardDescription>Sent as an APRS Quick Message that every responder’s phone receives.</CardDescription>
      </CardHeader>
      <CardContent>
        <form onSubmit={submit} noValidate className="flex flex-col gap-4">
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="tpl">Advisory template</Label>
            <Select
              items={templateItems}
              value=""
              onValueChange={(id) => {
                const t = templates.data?.data.find((x) => x.id === id);
                if (t) setBody(t.body);
              }}
            >
              <SelectTrigger id="tpl" className="w-full">
                <SelectValue />
              </SelectTrigger>
              <SelectContent>
                {(templates.data?.data ?? []).map((t) => (
                  <SelectItem key={t.id} value={t.id}>
                    {t.category} · {t.title}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
          </div>

          <div className="flex flex-col gap-1.5">
            <Label htmlFor="msg-body">Message</Label>
            <Textarea
              id="msg-body"
              rows={4}
              maxLength={MAX}
              value={body}
              // The radio frame is a single line, so line breaks become spaces.
              onChange={(e) => setBody(e.target.value.replace(/[\r\n]+/g, " "))}
              aria-invalid={error ? true : undefined}
              aria-describedby="msg-count msg-err"
            />
            <div className="flex justify-between text-xs">
              <p id="msg-err" className="text-destructive" aria-live="polite">
                {error}
              </p>
              <span id="msg-count" className={`tabular ${left <= 10 ? "text-destructive" : "text-muted-foreground"}`}>
                {body.length}/{MAX}
              </span>
            </div>
          </div>

          <fieldset className="flex flex-col gap-2">
            <legend className="mb-1 text-sm font-medium">Location sent with the message</legend>
            <RadioGroup value={mode} onValueChange={(v) => setMode(v as GpsMode)} className="gap-2">
              {(
                [
                  ["hq", "HQ location", "Uses the HQ coordinates from Settings."],
                  ["pin", "Map pin", "Drop a pin where the advisory applies."],
                  ["none", "No location", "Plain broadcast with no coordinates."],
                ] as const
              ).map(([value, label, hint]) => (
                <div key={value} className="flex items-start gap-2">
                  <RadioGroupItem id={`gps-${value}`} value={value} className="mt-0.5" />
                  <Label htmlFor={`gps-${value}`} className="flex flex-col items-start gap-0 font-normal">
                    <span className="font-medium">{label}</span>
                    <span className="text-xs text-muted-foreground">{hint}</span>
                  </Label>
                </div>
              ))}
            </RadioGroup>
          </fieldset>

          {mode === "pin" && (
            <div className="flex flex-col gap-2">
              <Suspense fallback={<Skeleton className="h-56" />}>
                <PinPickerMap
                  className="h-56 w-full rounded-md"
                  center={hq ?? FALLBACK_CENTER}
                  pin={pin}
                  barangays={[]}
                  onPick={(la, ln) => setPin([la, ln])}
                />
              </Suspense>
              <p className="tabular text-xs" aria-live="polite">
                {pin ? `${pin[0].toFixed(5)}, ${pin[1].toFixed(5)}` : <span className="text-destructive">Click the map to place the pin.</span>}
              </p>
            </div>
          )}

          <Button type="submit" disabled={busy || pinMissing || body.trim().length === 0}>
            <Send />
            {busy ? "Transmitting…" : "Transmit Broadcast"}
          </Button>
        </form>
      </CardContent>
    </Card>
  );
}
