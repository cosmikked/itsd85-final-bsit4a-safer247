import { Mic, MicOff } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { useMic, useMicLevel, type MicState } from "@/mic/context";

const LABEL: Record<MicState, { text: string; cls: string }> = {
  off: { text: "Off", cls: "border-border bg-muted text-muted-foreground" },
  starting: { text: "Starting", cls: "border-transparent bg-warning-soft text-on-warning-soft" },
  "needs-gesture": { text: "Waiting for a click", cls: "border-transparent bg-warning-soft text-on-warning-soft" },
  listening: { text: "Listening", cls: "border-transparent bg-success-soft text-on-success-soft" },
  "tx-muted": { text: "Muted while transmitting", cls: "border-transparent bg-warning-soft text-on-warning-soft" },
  denied: { text: "Blocked", cls: "border-transparent bg-danger-soft text-on-danger-soft" },
  unsupported: { text: "Not available", cls: "border-transparent bg-danger-soft text-on-danger-soft" },
  error: { text: "Problem", cls: "border-transparent bg-danger-soft text-on-danger-soft" },
};

function Row({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="flex items-baseline justify-between gap-4 border-b py-2 last:border-0">
      <dt className="text-sm text-muted-foreground">{label}</dt>
      <dd className="tabular text-right text-sm font-medium">{children}</dd>
    </div>
  );
}

function Meter() {
  const level = useMicLevel();
  return (
    <span
      role="meter"
      aria-label="Microphone level"
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={Math.round(level * 100)}
      className="block h-2 w-full overflow-hidden rounded-full bg-muted"
    >
      <span className="block h-full rounded-full bg-success transition-[width] duration-100" style={{ width: `${level * 100}%` }} />
    </span>
  );
}

/** The always-on microphone: status, level and how much it has sent, with a switch. */
export function MicCard() {
  const { state, gatewayOffline, stats, problem, start, stop } = useMic();
  const on = state === "listening" || state === "tx-muted" || state === "needs-gesture";
  const badge = LABEL[state];

  return (
    <Card>
      <CardHeader>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <CardTitle>Microphone</CardTitle>
          <Badge variant="outline" className={badge.cls}>
            {badge.text}
          </Badge>
        </div>
        <CardDescription>
          Listens through this computer’s microphone on every page and sends the raw audio to the gateway to be decoded.
          Voice filters are off, because they would damage the radio tones.
        </CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-4">
        {on && <Meter />}

        <dl>
          <Row label="Audio chunks sent">{stats.chunksSent}</Row>
          <Row label="Packets saved from the microphone">{stats.packetsSaved}</Row>
          <Row label="Chunks dropped (uploads fell behind)">{stats.dropped}</Row>
        </dl>

        {gatewayOffline && (
          <p role="alert" className="rounded-md border bg-danger-soft p-3 text-sm text-on-danger-soft">
            The gateway is offline, so the audio can’t be decoded right now. The microphone keeps listening and will resume
            when the gateway returns.
          </p>
        )}
        {(problem || stats.lastError) && (
          <p role="alert" className="text-sm text-destructive">
            {problem ?? stats.lastError}
          </p>
        )}

        <div className="flex flex-wrap items-center gap-3">
          {on ? (
            <Button variant="outline" onClick={() => void stop()}>
              <MicOff />
              Turn Microphone Off
            </Button>
          ) : (
            <Button disabled={state === "starting"} onClick={() => void start()}>
              <Mic />
              {state === "starting" ? "Starting…" : "Enable Microphone"}
            </Button>
          )}
        </div>

        <p className="text-xs text-muted-foreground">
          To test without a phone, play a sample recording (for example <code>qm_gps.wav</code>) out of the speakers near the
          microphone. The microphone only works on <code>localhost</code> or over HTTPS, and your browser asks for permission
          the first time.
        </p>
      </CardContent>
    </Card>
  );
}
