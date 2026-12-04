import { useEffect, useMemo, useState } from "react";
import { Volume2 } from "lucide-react";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { Label } from "@/components/ui/label";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { api, ApiClientError } from "@/lib/api";
import { timeAgo } from "@/lib/format";
import { playWavBase64 } from "@/lib/tx-audio";
import type {
  DispatchResponse,
  IncidentDetail,
  NearestResponder,
  NearestRespondersResponse,
  Responder,
} from "@/types/api";

interface Props {
  incident: IncidentDetail;
  nearest: NearestRespondersResponse | null;
  nearestLoading: boolean;
  activeResponders: Responder[];
  onDispatched: () => void;
}

export function DispatchPanel({ incident, nearest, nearestLoading, activeResponders, onDispatched }: Props) {
  const closed = incident.status === "resolved" || incident.status === "dismissed";
  const reassigning = incident.status === "dispatched";

  const [selected, setSelected] = useState<string>(incident.assigned_responder_id ?? "");
  const [sendRadio, setSendRadio] = useState(true);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<DispatchResponse | null>(null);
  const [audio, setAudio] = useState<string | null>(null);

  // Keep the selection in step with the server (e.g. after a reassign).
  useEffect(() => setSelected(incident.assigned_responder_id ?? ""), [incident.assigned_responder_id]);

  const nearestIds = useMemo(() => new Set((nearest?.data ?? []).map((r) => r.responder_id)), [nearest]);
  const others = activeResponders.filter((r) => !nearestIds.has(r.id));
  const selectedLabel = useMemo(() => {
    const n = nearest?.data.find((r) => r.responder_id === selected);
    return n?.call_sign ?? activeResponders.find((r) => r.id === selected)?.call_sign ?? "";
  }, [nearest, activeResponders, selected]);

  async function submit() {
    if (!selected) return;
    setPending(true);
    setError(null);
    setResult(null);
    try {
      const res = await api.post<DispatchResponse>(`/incident-reports/${incident.id}/dispatch`, {
        assigned_responder_id: selected,
        send_aprs_dispatch: sendRadio,
      });
      setResult(res);
      setAudio(res.audio_wav_base64);
      onDispatched();
      if (res.audio_wav_base64) {
        const ok = await playWavBase64(res.audio_wav_base64);
        if (ok) setAudio(null); // blocked playback leaves the Replay button visible
      }
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : "Dispatch failed. Try again.");
    } finally {
      setPending(false);
    }
  }

  async function replay() {
    if (!audio) return;
    if (await playWavBase64(audio)) setAudio(null);
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>{reassigning ? "Reassign Responder" : "Dispatch Responder"}</CardTitle>
        <CardDescription>
          {closed
            ? `This incident is ${incident.status}; dispatch is no longer available.`
            : "Nearest active units, ranked by distance from the last beacon."}
        </CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-4">
        {!closed && (
          <>
            {nearestLoading && !nearest && <p className="text-muted-foreground">Finding nearest responders…</p>}
            {nearest && !nearest.incident_has_location && (
              <p className="text-muted-foreground">
                This report has no location, so units can’t be ranked by distance. Choose any active responder below.
              </p>
            )}
            {nearest?.incident_has_location && nearest.data.length === 0 && (
              <p className="text-muted-foreground">No active responder has sent a beacon yet.</p>
            )}

            {nearest && nearest.data.length > 0 && (
              <RadioGroup
                aria-label="Nearest active responders"
                value={selected}
                onValueChange={(v) => setSelected(String(v))}
                className="gap-2"
              >
                {nearest.data.map((r, idx) => (
                  <NearestRow
                    key={r.responder_id}
                    rank={idx + 1}
                    r={r}
                    current={r.responder_id === incident.assigned_responder_id}
                  />
                ))}
              </RadioGroup>
            )}

            {others.length > 0 && (
              <div className="flex flex-col gap-1.5">
                <Label htmlFor="other-responder">Other active responder</Label>
                <Select
                  items={[
                    { value: "", label: "Choose…" },
                    ...others.map((r) => ({ value: r.id, label: r.call_sign })),
                  ]}
                  value={nearestIds.has(selected) ? "" : selected}
                  onValueChange={(v) => v && setSelected(String(v))}
                >
                  <SelectTrigger id="other-responder" className="w-full">
                    <SelectValue />
                  </SelectTrigger>
                  <SelectContent>
                    {others.map((r) => (
                      <SelectItem key={r.id} value={r.id}>
                        <span className="tabular">{r.call_sign}</span>
                        {r.display_name ? ` · ${r.display_name}` : ""}
                      </SelectItem>
                    ))}
                  </SelectContent>
                </Select>
              </div>
            )}

            <div className="flex items-center gap-2">
              <Checkbox
                id="send-radio"
                checked={sendRadio}
                onCheckedChange={(c) => setSendRadio(Boolean(c))}
              />
              <Label htmlFor="send-radio">Also send over radio</Label>
            </div>

            <div aria-live="polite" className="flex flex-col gap-2">
              {error && (
                <Alert variant="destructive">
                  <AlertDescription>{error}</AlertDescription>
                </Alert>
              )}
              {result && (
                <Alert>
                  <AlertTitle>
                    {reassigning ? "Reassigned" : "Dispatched"} {result.incident.assigned_responder_call_sign}
                  </AlertTitle>
                  <AlertDescription>
                    {result.dispatch_message === null
                      ? "Saved without a radio message."
                      : result.rf_gateway_offline
                        ? "RF Gateway is offline: the radio message is queued. Resend it from Messaging once the gateway is back."
                        : `Radio message ${result.dispatch_message.transmission_status}.`}
                  </AlertDescription>
                </Alert>
              )}
              {audio && (
                <Button variant="outline" size="sm" onClick={replay}>
                  <Volume2 />
                  Play Radio Audio
                </Button>
              )}
            </div>

            <Button onClick={submit} disabled={!selected || pending}>
              {pending
                ? "Sending…"
                : selected
                  ? `${reassigning ? "Reassign to" : "Dispatch"} ${selectedLabel}`
                  : "Select a Responder"}
            </Button>
          </>
        )}
      </CardContent>
    </Card>
  );
}

function NearestRow({ rank, r, current }: { rank: number; r: NearestResponder; current: boolean }) {
  const id = `nr-${r.responder_id}`;
  return (
    <div className="flex items-start gap-3 rounded-md border p-2.5 has-data-checked:border-primary has-data-checked:bg-primary-soft">
      <RadioGroupItem id={id} value={r.responder_id} className="mt-0.5" />
      <Label htmlFor={id} className="flex min-w-0 flex-1 flex-col items-start gap-0.5 font-normal">
        <span className="flex flex-wrap items-center gap-1.5">
          <span className="tabular text-xs text-muted-foreground">#{rank}</span>
          <span className="tabular font-semibold">{r.call_sign}</span>
          {current && <Badge variant="secondary">Assigned</Badge>}
          {r.busy_report_code && (
            <Badge variant="outline" className="border-transparent bg-muted text-muted-foreground">
              On <span className="tabular">{r.busy_report_code}</span>
            </Badge>
          )}
          {!r.is_registered && (
            <Badge variant="outline" className="border-transparent bg-warning-soft text-on-warning-soft">
              Unregistered
            </Badge>
          )}
        </span>
        <span className="text-xs text-muted-foreground">
          {r.display_name ? `${r.display_name} · ` : ""}
          {r.team_type}
        </span>
        <span className="tabular text-xs text-muted-foreground">
          {r.distance_km} km · beacon {timeAgo(r.recorded_at)}
          {r.barangay_name ? ` · ${r.barangay_name}` : ""}
        </span>
      </Label>
    </div>
  );
}
