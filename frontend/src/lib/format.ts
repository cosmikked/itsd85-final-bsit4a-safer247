const TZ = "Asia/Manila";

/** `08:42:15` in Asia/Manila (PRD §7.1: UTC on the wire, Manila in the UI). */
export function formatTime(iso: string): string {
  return new Date(iso).toLocaleTimeString("en-GB", { timeZone: TZ, hour12: false });
}

/** `05 Dec, 08:42` in Asia/Manila. */
export function formatDateTime(iso: string): string {
  const d = new Date(iso);
  const date = d.toLocaleDateString("en-GB", { timeZone: TZ, day: "2-digit", month: "short" });
  const time = d.toLocaleTimeString("en-GB", { timeZone: TZ, hour12: false, hour: "2-digit", minute: "2-digit" });
  return `${date}, ${time}`;
}

/** `2m ago` style relative time. */
export function timeAgo(iso: string, now: number = Date.now()): string {
  const s = Math.max(0, Math.round((now - new Date(iso).getTime()) / 1000));
  if (s < 60) return `${s}s ago`;
  const m = Math.round(s / 60);
  if (m < 60) return `${m}m ago`;
  const h = Math.round(m / 60);
  if (h < 24) return `${h}h ago`;
  return `${Math.round(h / 24)}d ago`;
}
