/**
 * Authenticated REST & SSE client for the SAFER 247 FastAPI backend.
 *
 * Uses relative `/api/...` paths so Vite's dev proxy forwards requests to
 * `http://127.0.0.1:8000` in development and Caddy proxies them in production.
 */

const SESSION_STORAGE_KEY = "safer247.auth.session";

export class ApiClientError extends Error {
  constructor(status, code, message, details = null) {
    super(message);
    this.name = "ApiClientError";
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

export function loadSession() {
  try {
    const raw = window.sessionStorage.getItem(SESSION_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    if (!parsed?.access_token || !parsed?.user) return null;
    return parsed;
  } catch {
    return null;
  }
}

export function saveSession(session) {
  window.sessionStorage.setItem(SESSION_STORAGE_KEY, JSON.stringify(session));
}

export function clearSession() {
  window.sessionStorage.removeItem(SESSION_STORAGE_KEY);
}

async function parseErrorResponse(response) {
  let payload = null;
  try {
    payload = await response.json();
  } catch {
    // Non-JSON error body (e.g. proxy 502 when FastAPI is not running yet).
  }

  const err = payload?.error;
  if (err && typeof err === "object") {
    return new ApiClientError(
      response.status,
      err.code || `HTTP_${response.status}`,
      err.message || response.statusText || "Request failed.",
      err.details || null,
    );
  }

  return new ApiClientError(
    response.status,
    `HTTP_${response.status}`,
    response.statusText || `Request failed with HTTP ${response.status}.`,
  );
}

async function jsonRequest(path, { method = "GET", token = null, body = null } = {}) {
  const headers = {};
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  }
  if (body !== null) {
    headers["Content-Type"] = "application/json";
  }

  const response = await fetch(path, {
    method,
    headers,
    body: body !== null ? JSON.stringify(body) : undefined,
  });

  if (!response.ok) {
    throw await parseErrorResponse(response);
  }
  if (response.status === 204) {
    return null;
  }
  return response.json();
}

export async function login(username, password) {
  return jsonRequest("/api/v1/auth/login", {
    method: "POST",
    body: { username, password },
  });
}

export async function getRfStatus(token) {
  return jsonRequest("/api/v1/rf/status", { token });
}

export async function sendQuickMessage(token, { body, useGps = true }) {
  return jsonRequest("/api/v1/messages", {
    method: "POST",
    token,
    body: {
      body,
      use_gps: useGps,
    },
  });
}

/**
 * Forward raw 48 kHz mono PCM16 bytes or a 48 kHz WAV file to FastAPI -> rf-gateway.
 */
export async function ingestAudio(
  token,
  audioData,
  { mode = "auto", contentType = "application/octet-stream", flushSilenceMs = 0 } = {},
) {
  const params = new URLSearchParams({
    mode,
    flush_silence_ms: String(flushSilenceMs),
  });

  const response = await fetch(`/api/v1/rf/audio-ingest?${params.toString()}`, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${token}`,
      "Content-Type": contentType,
    },
    body: audioData,
  });

  if (!response.ok) {
    throw await parseErrorResponse(response);
  }
  return response.json();
}

/**
 * Subscribe to authenticated SSE `/api/v1/rf/events` using `fetch()` streaming
 * (native `EventSource` cannot attach `Authorization: Bearer` headers).
 *
 * Returns a cleanup function that aborts the stream and stops reconnects.
 */
export function subscribeRfEvents(token, { onEvent, onStatusChange, onAuthExpired }) {
  let stopped = false;
  let controller = null;
  let reconnectTimer = null;

  const parseSseBlock = (block) => {
    const lines = block.split("\n");
    let eventName = "message";
    const dataLines = [];

    for (const rawLine of lines) {
      const line = rawLine.replace(/\r$/, "");
      if (!line || line.startsWith(":")) {
        // Comment lines such as `: connected` or `: keepalive`.
        continue;
      }
      if (line.startsWith("event:")) {
        eventName = line.slice("event:".length).trim();
      } else if (line.startsWith("data:")) {
        dataLines.push(line.slice("data:".length).trimStart());
      }
    }

    if (dataLines.length === 0) return;
    const rawData = dataLines.join("\n");
    let parsedData = rawData;
    try {
      parsedData = JSON.parse(rawData);
    } catch {
      // Keep plain text payload if not valid JSON.
    }

    onEvent?.({
      id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
      event: eventName,
      data: parsedData,
      receivedAt: new Date().toISOString(),
    });
  };

  const connect = async () => {
    if (stopped) return;
    controller = new AbortController();
    onStatusChange?.("connecting");

    try {
      const response = await fetch("/api/v1/rf/events", {
        method: "GET",
        headers: {
          Authorization: `Bearer ${token}`,
          Accept: "text/event-stream",
        },
        cache: "no-store",
        signal: controller.signal,
      });

      if (response.status === 401) {
        onStatusChange?.("disconnected");
        onAuthExpired?.();
        return;
      }

      if (!response.ok || !response.body) {
        throw new Error(`SSE HTTP ${response.status}`);
      }

      onStatusChange?.("connected");

      const reader = response.body.getReader();
      const decoder = new TextDecoder("utf-8");
      let buffer = "";

      while (!stopped) {
        const { done, value } = await reader.read();
        if (done) break;

        buffer += decoder.decode(value, { stream: true }).replace(/\r\n/g, "\n");
        let boundaryIndex = buffer.indexOf("\n\n");
        while (boundaryIndex !== -1) {
          const block = buffer.slice(0, boundaryIndex);
          buffer = buffer.slice(boundaryIndex + 2);
          parseSseBlock(block);
          boundaryIndex = buffer.indexOf("\n\n");
        }
      }
    } catch (err) {
      if (stopped || err?.name === "AbortError") {
        return;
      }
    }

    if (!stopped) {
      onStatusChange?.("reconnecting");
      reconnectTimer = window.setTimeout(connect, 2500);
    }
  };

  connect();

  return () => {
    stopped = true;
    if (reconnectTimer !== null) {
      window.clearTimeout(reconnectTimer);
    }
    if (controller) {
      controller.abort();
    }
    onStatusChange?.("disconnected");
  };
}
