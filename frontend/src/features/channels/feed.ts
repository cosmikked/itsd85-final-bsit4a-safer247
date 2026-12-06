import type { IncidentReport, Message } from "@/types/api";

export type FeedFilter = "all" | "incidents" | "messages";

/** One row in the channel: a radio message or an incident report card. */
export type FeedItem =
  | { type: "message"; key: string; at: string; message: Message }
  | { type: "incident"; key: string; at: string; incident: IncidentReport };

/** Packet kinds that never show as chat: beacons are on the map, incident packets are shown as cards. */
export const HIDDEN_KINDS = "beacon,incident_report";

export function messageItem(message: Message): FeedItem {
  // Outgoing rows keep `created_at` so a resend never makes the bubble jump to the bottom.
  const at = message.direction === "incoming" ? (message.received_at ?? message.created_at) : message.created_at;
  return { type: "message", key: `m:${message.id}`, at, message };
}

export function incidentItem(incident: IncidentReport): FeedItem {
  return { type: "incident", key: `i:${incident.id}`, at: incident.reported_at, incident };
}

/** True for rows the thread must not show even if they arrive over a live event. */
export function isHiddenKind(message: Message): boolean {
  const kind = message.decoded_payload?.kind;
  return kind === "beacon" || kind === "incident_report";
}

/** Merge new rows into the thread (newer data wins on the same id), oldest first. */
export function mergeItems(current: FeedItem[], incoming: FeedItem[]): FeedItem[] {
  const byKey = new Map<string, FeedItem>();
  for (const item of current) byKey.set(item.key, item);
  for (const item of incoming) byKey.set(item.key, item);
  return [...byKey.values()].sort((a, b) => Date.parse(a.at) - Date.parse(b.at) || a.key.localeCompare(b.key));
}

/** Client-side check for rows that arrive live while a search is active. */
export function matchesQuery(item: FeedItem, q: string): boolean {
  const needle = q.trim().toLowerCase();
  if (!needle) return true;
  const hay =
    item.type === "message"
      ? `${item.message.body} ${item.message.raw_tnc2 ?? ""}`
      : `${item.incident.report_code} ${item.incident.details} ${item.incident.incident_type_name ?? ""} ${item.incident.raw_incident_type_name ?? ""}`;
  return hay.toLowerCase().includes(needle);
}
