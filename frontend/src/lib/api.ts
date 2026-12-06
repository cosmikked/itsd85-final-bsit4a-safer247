/**
 * Typed REST client for the SAFER 247 backend.
 * Relative `/api/...` paths: Vite proxies in dev, Caddy in production.
 */
import type { ApiErrorBody, TokenResponse } from "@/types/api";
import { clearSession, loadSession, saveSession } from "@/lib/session";

export class ApiClientError extends Error {
  readonly status: number;
  readonly code: string;
  readonly details: unknown;

  constructor(status: number, code: string, message: string, details: unknown = null) {
    super(message);
    this.name = "ApiClientError";
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

/** Called when a refresh fails so the auth provider can drop to the login screen. */
let onSessionExpired: (() => void) | null = null;
export function setSessionExpiredHandler(fn: (() => void) | null): void {
  onSessionExpired = fn;
}

async function toError(res: Response): Promise<ApiClientError> {
  try {
    const body = (await res.json()) as Partial<ApiErrorBody>;
    if (body.error) {
      return new ApiClientError(res.status, body.error.code, body.error.message, body.error.details);
    }
  } catch {
    /* non-JSON body */
  }
  return new ApiClientError(res.status, "HTTP_ERROR", res.statusText || "Request failed");
}

let refreshing: Promise<boolean> | null = null;

/** Single-flight silent refresh: concurrent 401s share one /auth/refresh call. */
function refreshTokens(): Promise<boolean> {
  refreshing ??= (async () => {
    const session = loadSession();
    if (!session) return false;
    const res = await fetch("/api/v1/auth/refresh", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ refresh_token: session.refresh_token }),
    });
    if (!res.ok) return false;
    const next = (await res.json()) as TokenResponse;
    saveSession({
      access_token: next.access_token,
      refresh_token: next.refresh_token,
      user: next.user,
    });
    return true;
  })()
    .catch(() => false)
    .finally(() => {
      refreshing = null;
    });
  return refreshing;
}

/** For the live event stream: refresh the access token once; false means the session is over. */
export const refreshSession = refreshTokens;

/** Drop the stored session and send the user to the login screen. */
export function expireSession(): void {
  clearSession();
  onSessionExpired?.();
}

async function request<T>(method: string, path: string, body?: unknown, retry = true): Promise<T> {
  const headers: Record<string, string> = {};
  // A File/Blob is sent as-is (audio uploads); anything else is JSON.
  const raw = body instanceof Blob;
  if (body !== undefined) headers["Content-Type"] = raw ? body.type || "application/octet-stream" : "application/json";
  const token = loadSession()?.access_token;
  if (token) headers.Authorization = `Bearer ${token}`;

  const res = await fetch(`/api/v1${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : raw ? body : JSON.stringify(body),
  });

  if (res.status === 401 && retry && token && path !== "/auth/login") {
    if (await refreshTokens()) return request<T>(method, path, body, false);
    clearSession();
    onSessionExpired?.();
  }
  if (!res.ok) throw await toError(res);
  if (res.status === 204) return undefined as T;
  return (await res.json()) as T;
}

export const api = {
  get: <T>(path: string) => request<T>("GET", path),
  post: <T>(path: string, body?: unknown) => request<T>("POST", path, body),
  /** POST a file as the raw request body (e.g. a WAV for `/rf/audio-ingest`). */
  upload: <T>(path: string, file: Blob) => request<T>("POST", path, file),
  patch: <T>(path: string, body?: unknown) => request<T>("PATCH", path, body),
  del: (path: string) => request<void>("DELETE", path),
};
