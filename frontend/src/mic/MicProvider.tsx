import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { createLevelStore, MicContext, type MicState, type MicStats } from "@/mic/context";
import { api, ApiClientError } from "@/lib/api";
import { createMicCapture, type MicCapture } from "@/lib/mic-capture";
import { onTxPlayback } from "@/lib/tx-audio";
import type { RfAudioIngestResult } from "@/types/api";

const INGEST_PATH = "/rf/audio-ingest?mode=stream&flush_silence_ms=0";
const PREF_KEY = "safer247.mic"; // "on" once the dispatcher has enabled the mic on this browser
const MAX_QUEUE = 20; // 10 s of audio; beyond that the oldest chunk is dropped

const EMPTY_STATS: MicStats = { chunksSent: 0, packetsSaved: 0, dropped: 0, lastError: null };

function describe(err: unknown): { state: MicState; problem: string } {
  const name = err instanceof DOMException ? err.name : "";
  if (name === "NotAllowedError" || name === "SecurityError") {
    return { state: "denied", problem: "Microphone access is blocked. Allow it from the lock icon in the address bar, then try again." };
  }
  if (name === "NotFoundError") return { state: "error", problem: "No microphone was found on this computer." };
  if (name === "NotReadableError") return { state: "error", problem: "The microphone is in use by another program." };
  return { state: "error", problem: err instanceof Error ? err.message : "The microphone could not be started." };
}

/**
 * The Always-On Mic Bridge: listens through the laptop microphone on every page and sends raw
 * 500 ms audio chunks, in order, to `/rf/audio-ingest`. Decoded packets then arrive via the live stream.
 */
export function MicProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<MicState>("off");
  const [problem, setProblem] = useState<string | null>(null);
  const [gatewayOffline, setGatewayOffline] = useState(false);
  const [stats, setStats] = useState<MicStats>(EMPTY_STATS);
  const [levels] = useState(createLevelStore);

  const capture = useRef<MicCapture | null>(null);
  const starting = useRef(false);
  const queue = useRef<ArrayBuffer[]>([]);
  const draining = useRef(false);
  const transmitting = useRef(false);

  // Send queued chunks one at a time so Direwolf hears the audio in order.
  const drain = useCallback(async () => {
    if (draining.current) return;
    draining.current = true;
    try {
      for (let chunk = queue.current.shift(); chunk; chunk = queue.current.shift()) {
        try {
          const res = await api.upload<RfAudioIngestResult>(INGEST_PATH, new Blob([chunk], { type: "application/octet-stream" }));
          setGatewayOffline(false);
          setStats((s) => ({ ...s, chunksSent: s.chunksSent + 1, packetsSaved: s.packetsSaved + res.events.length, lastError: null }));
        } catch (err) {
          if (err instanceof ApiClientError && err.code === "RF_GATEWAY_OFFLINE") {
            setGatewayOffline(true);
            queue.current = []; // don't build a backlog of audio nobody can decode
          } else {
            setStats((s) => ({ ...s, lastError: err instanceof Error ? err.message : "Upload failed" }));
          }
        }
      }
    } finally {
      draining.current = false;
    }
  }, []);

  const onChunk = useCallback(
    (pcm: ArrayBuffer) => {
      queue.current.push(pcm);
      if (queue.current.length > MAX_QUEUE) {
        queue.current.shift();
        setStats((s) => ({ ...s, dropped: s.dropped + 1 }));
      }
      void drain();
    },
    [drain],
  );

  const start = useCallback(async () => {
    if (capture.current || starting.current) return;
    if (!navigator.mediaDevices?.getUserMedia) {
      setState("unsupported");
      setProblem("This page can't use the microphone. Open it over HTTPS or on localhost.");
      return;
    }
    starting.current = true;
    setState("starting");
    setProblem(null);
    try {
      const cap = await createMicCapture({ onPcmChunk: onChunk, onLevel: levels.set });
      capture.current = cap;
      cap.setMuted(transmitting.current);
      window.localStorage.setItem(PREF_KEY, "on");
      if (cap.isRunning()) {
        setState(transmitting.current ? "tx-muted" : "listening");
      } else {
        // After a reload the browser wants one click before it lets audio run.
        setState("needs-gesture");
        const resume = () => {
          void cap.resume().then((running) => {
            if (running) setState(transmitting.current ? "tx-muted" : "listening");
          });
        };
        window.addEventListener("pointerdown", resume, { once: true });
        window.addEventListener("keydown", resume, { once: true });
      }
    } catch (err) {
      const d = describe(err);
      setState(d.state);
      setProblem(d.problem);
    } finally {
      starting.current = false;
    }
  }, [levels.set, onChunk]);

  const stop = useCallback(async () => {
    window.localStorage.setItem(PREF_KEY, "off");
    const cap = capture.current;
    capture.current = null;
    queue.current = [];
    setGatewayOffline(false);
    setProblem(null);
    setState("off");
    await cap?.stop();
  }, []);

  // Half-duplex: stay silent while our own radio audio plays (tx-audio adds the 500 ms tail).
  useEffect(
    () =>
      onTxPlayback((playing) => {
        transmitting.current = playing;
        capture.current?.setMuted(playing);
        if (playing) queue.current = [];
        setState((s) => (playing && s === "listening" ? "tx-muted" : !playing && s === "tx-muted" ? "listening" : s));
      }),
    [],
  );

  // Come back on by itself if it was on before and the browser already remembers the permission.
  useEffect(() => {
    if (window.localStorage.getItem(PREF_KEY) !== "on") return;
    let cancelled = false;
    navigator.permissions
      ?.query({ name: "microphone" as PermissionName })
      .then((p) => {
        if (!cancelled && p.state === "granted") void start();
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [start]);

  // Release the microphone when the console closes or you sign out.
  useEffect(
    () => () => {
      void capture.current?.stop();
      capture.current = null;
    },
    [],
  );

  const value = useMemo(
    () => ({ state, gatewayOffline, stats, problem, levels, start, stop }),
    [state, gatewayOffline, stats, problem, levels, start, stop],
  );
  return <MicContext.Provider value={value}>{children}</MicContext.Provider>;
}
