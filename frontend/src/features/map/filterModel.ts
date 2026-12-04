import type { IncidentReport, IncidentStatus, TrackedResponder } from "@/types/api";

/** URL keys for the map view (viewport is deliberately not stored). */
export const MAP_KEYS = ["status", "type", "team", "date", "inc", "res", "inactive", "trails", "window"] as const;

export const MAP_DEFAULTS = {
  status: "open,dispatched",
  date: "all",
  trails: "1",
  window: "2h",
} as const;

export const ALL_STATUSES: IncidentStatus[] = ["open", "dispatched", "resolved", "dismissed"];

export const DATE_PRESETS = [
  { value: "24h", label: "24 h", ms: 24 * 3600_000 },
  { value: "7d", label: "7 days", ms: 7 * 24 * 3600_000 },
  { value: "30d", label: "30 days", ms: 30 * 24 * 3600_000 },
  { value: "all", label: "All", ms: null },
] as const;

export const TRAIL_WINDOWS = [
  { value: "30m", label: "30 min", ms: 30 * 60_000 },
  { value: "2h", label: "2 h", ms: 2 * 3600_000 },
  { value: "6h", label: "6 h", ms: 6 * 3600_000 },
] as const;

export const UNLISTED = "unlisted";
/** Sentinel: nothing selected (an empty URL value would fall back to the default). */
export const NONE = "none";

export function parseStatuses(v: string): IncidentStatus[] {
  if (v === NONE) return [];
  return v.split(",").filter((s): s is IncidentStatus => (ALL_STATUSES as string[]).includes(s));
}

/** Empty = no restriction (all types / all teams). */
export const parseList = (v: string, sep: string): string[] => (v ? v.split(sep).filter(Boolean) : []);

export function dateFromIso(preset: string, now = Date.now()): string | null {
  const p = DATE_PRESETS.find((d) => d.value === preset);
  return p && p.ms !== null ? new Date(now - p.ms).toISOString() : null;
}

export function matchesType(i: IncidentReport, types: string[]): boolean {
  if (types.length === 0) return true;
  return i.is_unlisted_type || i.incident_type_id === null
    ? types.includes(UNLISTED)
    : types.includes(String(i.incident_type_id));
}

/** Keep only trail points inside the window; the API returns the last N fixes, not a time range. */
export function trimTrail(r: TrackedResponder, windowValue: string, now = Date.now()) {
  const ms = TRAIL_WINDOWS.find((w) => w.value === windowValue)?.ms ?? 2 * 3600_000;
  return r.trail.filter((p) => now - new Date(p.recorded_at).getTime() <= ms);
}
