import { Mic, MicOff, TriangleAlert } from "lucide-react";
import { Button } from "@/components/ui/button";
import { useMic, useMicLevel } from "@/mic/context";

function LevelBar() {
  const level = useMicLevel();
  return (
    <span
      role="meter"
      aria-label="Microphone level"
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={Math.round(level * 100)}
      className="hidden h-1.5 w-16 overflow-hidden rounded-full bg-muted sm:block"
    >
      <span className="block h-full rounded-full bg-success transition-[width] duration-100" style={{ width: `${level * 100}%` }} />
    </span>
  );
}

/** Header indicator for the Mic Bridge: Enable Mic, RF Listening with a level bar, or a problem. */
export function MicStatus() {
  const { state, gatewayOffline, problem, start, stop } = useMic();

  if (gatewayOffline && (state === "listening" || state === "tx-muted")) {
    return (
      <span role="alert" className="flex items-center gap-1.5 rounded-md bg-danger-soft px-2 py-1 text-xs font-medium text-on-danger-soft">
        <TriangleAlert aria-hidden className="size-3.5" />
        <span className="hidden sm:inline">RF Gateway Offline</span>
        <span className="sr-only sm:hidden">RF Gateway Offline</span>
      </span>
    );
  }

  if (state === "off" || state === "starting") {
    return (
      <Button size="sm" variant="outline" disabled={state === "starting"} onClick={() => void start()}>
        <Mic />
        <span className="hidden sm:inline">{state === "starting" ? "Starting…" : "Enable Mic"}</span>
        <span className="sr-only sm:hidden">Enable Mic</span>
      </Button>
    );
  }

  if (state === "denied" || state === "unsupported" || state === "error") {
    return (
      <Button size="sm" variant="outline" title={problem ?? undefined} onClick={() => void start()} className="text-destructive">
        <MicOff />
        <span className="hidden sm:inline">{state === "denied" ? "Mic Blocked" : "Mic Problem"}</span>
        <span className="sr-only sm:hidden">{problem}</span>
      </Button>
    );
  }

  const label =
    state === "needs-gesture" ? "Click anywhere to start listening" : state === "tx-muted" ? "Transmitting, mic muted" : "RF Listening";
  const dot = state === "listening" ? "bg-success" : "bg-warning";
  return (
    <span className="flex items-center gap-2 text-xs font-medium" role="status">
      <span aria-hidden className={`size-2 rounded-full ${dot}`} />
      <span className="hidden sm:inline">{label}</span>
      <span className="sr-only sm:hidden">{label}</span>
      {state === "listening" && <LevelBar />}
      <Button size="sm" variant="outline" title="Stop listening and release the microphone" onClick={() => void stop()}>
        Turn Off
        <span className="sr-only"> microphone</span>
      </Button>
    </span>
  );
}
