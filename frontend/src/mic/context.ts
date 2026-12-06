import { createContext, useContext, useSyncExternalStore } from "react";

export type MicState =
  | "off" // not listening (never started, or stopped)
  | "starting"
  | "needs-gesture" // allowed, but the browser wants one click before audio can run
  | "listening"
  | "tx-muted" // muted while our own transmission plays
  | "denied" // permission refused
  | "unsupported" // no microphone API (needs HTTPS or localhost)
  | "error";

export interface MicStats {
  chunksSent: number;
  packetsSaved: number;
  /** Chunks thrown away because uploads fell too far behind. */
  dropped: number;
  lastError: string | null;
}

/** Loudness meter kept outside React state so ~10 updates a second only redraw the meter itself. */
export interface LevelStore {
  get: () => number;
  set: (rms: number) => void;
  subscribe: (fn: () => void) => () => void;
}

export function createLevelStore(): LevelStore {
  let shown = 0;
  let lastNotify = 0;
  const subscribers = new Set<() => void>();
  return {
    get: () => shown,
    set(rms) {
      const now = performance.now();
      if (rms !== 0 && now - lastNotify < 100) return;
      lastNotify = now;
      shown = rms === 0 ? 0 : Math.min(1, Math.sqrt(rms) * 1.5); // speech is quiet; stretch it for the eye
      subscribers.forEach((fn) => fn());
    },
    subscribe(fn) {
      subscribers.add(fn);
      return () => subscribers.delete(fn);
    },
  };
}

export interface MicContextValue {
  state: MicState;
  /** True while the last upload found rf-gateway unreachable. */
  gatewayOffline: boolean;
  stats: MicStats;
  /** Human-readable reason when `state` is `error`, `denied` or `unsupported`. */
  problem: string | null;
  levels: LevelStore;
  start: () => Promise<void>;
  stop: () => Promise<void>;
}

export const MicContext = createContext<MicContextValue | null>(null);

export function useMic(): MicContextValue {
  const ctx = useContext(MicContext);
  if (!ctx) throw new Error("useMic must be used inside <MicProvider>");
  return ctx;
}

/** Current loudness, 0..1. */
export function useMicLevel(): number {
  const { levels } = useMic();
  return useSyncExternalStore(levels.subscribe, levels.get);
}
