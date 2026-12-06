import { lazy, Suspense, useState, type FormEvent, type RefObject } from "react";
import { ArrowUp, ChevronDown, MapPin } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import { Skeleton } from "@/components/ui/skeleton";
import type { SendPayload } from "@/features/channels/useTransmit";
import { useApi } from "@/hooks/use-api";
import { useList } from "@/hooks/use-list";
import type { AdvisoryTemplate, AppSettings } from "@/types/api";

const PinPickerMap = lazy(() => import("@/features/incidents/form/PinPickerMap"));
const MAX = 175; // [QM] body budget
const CHIP_COUNT = 4;
const FALLBACK_CENTER: [number, number] = [7.9186, 125.3286]; // San Fernando, Bukidnon

type GpsMode = "hq" | "pin" | "none";
const MODE_LABEL: Record<GpsMode, string> = { hq: "HQ location", pin: "Map pin", none: "No location" };

function validate(body: string): string | null {
  if (!body.trim()) return "Write a message to broadcast.";
  if (/[^\x20-\x7E]/.test(body)) return "Use plain letters, numbers and punctuation only (no emoji or accented characters).";
  return null;
}

interface Props {
  busy: boolean;
  onSend: (p: SendPayload) => Promise<boolean>;
  inputRef: RefObject<HTMLInputElement | null>;
}

export function ChannelComposer({ busy, onSend, inputRef }: Props) {
  const [body, setBody] = useState("");
  const [mode, setMode] = useState<GpsMode>("hq");
  const [pin, setPin] = useState<[number, number] | null>(null);
  const [locationOpen, setLocationOpen] = useState(false);
  const [touched, setTouched] = useState(false);

  const templates = useList<AdvisoryTemplate>("/advisory-templates", { limit: 100 });
  const settings = useApi<AppSettings>("/settings");
  const hq: [number, number] = settings.data ? [settings.data.hq_latitude, settings.data.hq_longitude] : FALLBACK_CENTER;

  const all = templates.data?.data ?? [];
  const chips = all.slice(0, CHIP_COUNT);
  const more = all.slice(CHIP_COUNT);

  const error = touched ? validate(body) : null;
  const pinMissing = mode === "pin" && pin === null;
  const left = MAX - body.length;

  function applyTemplate(t: AdvisoryTemplate) {
    setBody(t.body.replace(/[\r\n]+/g, " ").slice(0, MAX));
    inputRef.current?.focus();
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    setTouched(true);
    if (validate(body)) return;
    if (pinMissing) {
      setLocationOpen(true);
      return;
    }
    const text = body.trim();
    const payload: SendPayload =
      mode === "none"
        ? { body: text, use_gps: false }
        : mode === "pin" && pin
          ? { body: text, use_gps: true, lat: pin[0], lng: pin[1] }
          : { body: text, use_gps: true }; // the server fills in the HQ coordinates
    if (await onSend(payload)) {
      setBody("");
      setTouched(false);
    }
  }

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-2 border-t p-3">
      {all.length > 0 && (
        <div className="flex flex-wrap items-center gap-1.5" role="group" aria-label="Quick replies from advisory templates">
          {chips.map((t) => (
            <Button
              key={t.id}
              type="button"
              size="sm"
              variant="outline"
              className="max-w-full rounded-full"
              title={t.body}
              onClick={() => applyTemplate(t)}
            >
              <span className="truncate">{t.title}</span>
            </Button>
          ))}
          {more.length > 0 && (
            <DropdownMenu>
              <DropdownMenuTrigger render={<Button type="button" size="sm" variant="ghost" className="rounded-full" />}>
                More
                <ChevronDown />
              </DropdownMenuTrigger>
              <DropdownMenuContent align="start" className="max-h-72 w-72 overflow-y-auto">
                {more.map((t) => (
                  <DropdownMenuItem key={t.id} onClick={() => applyTemplate(t)}>
                    <span className="flex min-w-0 flex-col">
                      <span className="truncate font-medium">{t.title}</span>
                      <span className="truncate text-xs text-muted-foreground">{t.category}</span>
                    </span>
                  </DropdownMenuItem>
                ))}
              </DropdownMenuContent>
            </DropdownMenu>
          )}
        </div>
      )}

      <div className="flex items-center gap-2">
        <Button
          type="button"
          variant="outline"
          size="sm"
          onClick={() => setLocationOpen(true)}
          aria-label={`Location sent with the message: ${MODE_LABEL[mode]}. Change`}
          className={pinMissing ? "border-destructive text-destructive" : undefined}
        >
          <MapPin />
          <span className="hidden sm:inline">{mode === "pin" && pin ? "Pin set" : MODE_LABEL[mode]}</span>
        </Button>
        <Label htmlFor="channel-input" className="sr-only">
          Broadcast message to all units
        </Label>
        <Input
          id="channel-input"
          ref={inputRef}
          value={body}
          maxLength={MAX}
          autoComplete="off"
          placeholder="Type a broadcast message to all units…"
          onChange={(e) => setBody(e.target.value.replace(/[\r\n]+/g, " "))}
          aria-invalid={error ? true : undefined}
          aria-describedby="channel-input-help"
          className="flex-1"
        />
        <Button type="submit" size="icon" disabled={busy || body.trim().length === 0} aria-label="Transmit broadcast">
          <ArrowUp />
        </Button>
      </div>

      <div id="channel-input-help" className="flex justify-between gap-2 text-xs">
        <p className="text-destructive" aria-live="polite">
          {error ?? (pinMissing ? "Place a map pin, or choose another location option." : null)}
        </p>
        <span className={`tabular shrink-0 ${left <= 10 ? "text-destructive" : "text-muted-foreground"}`}>
          {body.length}/{MAX}
        </span>
      </div>

      <Dialog open={locationOpen} onOpenChange={setLocationOpen}>
        <DialogContent className="max-h-[90svh] overflow-y-auto sm:max-w-lg">
          <DialogHeader>
            <DialogTitle>Location Sent With The Message</DialogTitle>
            <DialogDescription>Responders’ phones receive this position along with your text.</DialogDescription>
          </DialogHeader>
          <RadioGroup value={mode} onValueChange={(v) => setMode(v as GpsMode)} className="gap-3">
            {(
              [
                ["hq", "Uses the HQ coordinates from Settings."],
                ["pin", "Drop a pin where the advisory applies."],
                ["none", "Plain broadcast with no coordinates."],
              ] as const
            ).map(([value, hint]) => (
              <div key={value} className="flex items-start gap-2">
                <RadioGroupItem id={`gps-${value}`} value={value} className="mt-0.5" />
                <Label htmlFor={`gps-${value}`} className="flex flex-col items-start gap-0 font-normal">
                  <span className="font-medium">{MODE_LABEL[value]}</span>
                  <span className="text-xs text-muted-foreground">{hint}</span>
                </Label>
              </div>
            ))}
          </RadioGroup>
          {mode === "pin" && (
            <div className="flex flex-col gap-2">
              <Suspense fallback={<Skeleton className="h-60" />}>
                <PinPickerMap
                  className="h-60 w-full rounded-md"
                  center={hq}
                  pin={pin}
                  barangays={[]}
                  onPick={(la, ln) => setPin([la, ln])}
                />
              </Suspense>
              <p className="tabular text-xs" aria-live="polite">
                {pin ? (
                  `${pin[0].toFixed(5)}, ${pin[1].toFixed(5)}`
                ) : (
                  <span className="text-destructive">Click the map to place the pin.</span>
                )}
              </p>
            </div>
          )}
          <Button type="button" className="w-fit self-end" disabled={pinMissing} onClick={() => setLocationOpen(false)}>
            Done
          </Button>
        </DialogContent>
      </Dialog>
    </form>
  );
}
