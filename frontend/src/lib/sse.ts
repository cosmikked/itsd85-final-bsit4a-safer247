/**
 * Minimal Server-Sent Events client built on `fetch`.
 * The browser's own `EventSource` cannot send an `Authorization: Bearer` header, and the backend
 * (`GET /api/v1/rf/events`) requires one, so we read the stream ourselves.
 */
import { expireSession, refreshSession } from "@/lib/api";
import { loadSession } from "@/lib/session";

export type StreamStatus = "connecting" | "open" | "reconnecting";

export interface StreamEvent {
  event: string;
  data: unknown;
}

const URL = "/api/v1/rf/events";
const SILENCE_LIMIT_MS = 45_000; // server sends a keepalive comment every 15 s
const BACKOFF_MS = [1_000, 2_000, 5_000, 10_000, 15_000];

/** Parse one raw frame (`event: x\ndata: {...}`). Comments (`: keepalive`) and bad JSON give null. */
export function parseFrame(frame: string): StreamEvent | null {
  let event = "message";
  const data: string[] = [];
  for (const line of frame.split("\n")) {
    if (!line || line.startsWith(":")) continue;
    if (line.startsWith("event:")) event = line.slice(6).trim();
    else if (line.startsWith("data:")) data.push(line.slice(5).replace(/^ /, ""));
  }
  if (data.length === 0) return null;
  try {
    return { event, data: JSON.parse(data.join("\n")) };
  } catch {
    return null;
  }
}

/**
 * Open the stream and keep it open (auto-reconnect with backoff).
 * Returns a function that closes it for good.
 */
export function openEventStream(
  onEvent: (e: StreamEvent) => void,
  onStatus: (s: StreamStatus) => void,
): () => void {
  const stop = new AbortController();
  let attempt = 0;

  async function connect(): Promise<void> {
    const ctrl = new AbortController();
    const onStop = () => ctrl.abort();
    stop.signal.addEventListener("abort", onStop);
    let watchdog: number | undefined;
    const arm = () => {
      window.clearTimeout(watchdog);
      watchdog = window.setTimeout(() => ctrl.abort(), SILENCE_LIMIT_MS);
    };

    try {
      let token = loadSession()?.access_token;
      if (!token) return void stop.abort();

      arm();
      let res = await fetch(URL, {
        headers: { Authorization: `Bearer ${token}`, Accept: "text/event-stream" },
        signal: ctrl.signal,
      });
      if (res.status === 401) {
        if (!(await refreshSession())) {
          expireSession();
          return void stop.abort();
        }
        token = loadSession()?.access_token;
        res = await fetch(URL, {
          headers: { Authorization: `Bearer ${token ?? ""}`, Accept: "text/event-stream" },
          signal: ctrl.signal,
        });
      }
      if (!res.ok || !res.body) throw new Error(`stream ${res.status}`);

      attempt = 0;
      onStatus("open");
      const reader = res.body.getReader();
      const decoder = new TextDecoder();
      let buffer = "";
      for (;;) {
        const { value, done } = await reader.read();
        if (done) break;
        arm();
        buffer += decoder.decode(value, { stream: true }).replace(/\r\n/g, "\n");
        let cut: number;
        while ((cut = buffer.indexOf("\n\n")) !== -1) {
          const parsed = parseFrame(buffer.slice(0, cut));
          buffer = buffer.slice(cut + 2);
          if (parsed) onEvent(parsed);
        }
      }
    } catch {
      /* dropped, aborted by the watchdog, or network error: fall through to reconnect */
    } finally {
      window.clearTimeout(watchdog);
      stop.signal.removeEventListener("abort", onStop);
    }
  }

  void (async () => {
    onStatus("connecting");
    while (!stop.signal.aborted) {
      await connect();
      if (stop.signal.aborted) break;
      onStatus("reconnecting");
      const wait = BACKOFF_MS[Math.min(attempt, BACKOFF_MS.length - 1)] ?? 15_000;
      attempt += 1;
      await new Promise<void>((resolve) => {
        const t = window.setTimeout(resolve, wait);
        stop.signal.addEventListener("abort", () => (window.clearTimeout(t), resolve()), { once: true });
      });
    }
  })();

  return () => stop.abort();
}
