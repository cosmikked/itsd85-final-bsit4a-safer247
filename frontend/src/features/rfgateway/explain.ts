import { ApiClientError } from "@/lib/api";
import type { RfAudioIngestResult } from "@/types/api";

export type Tone = "success" | "warning" | "error" | "info";

export interface Explanation {
  tone: Tone;
  headline: string;
  /** Plain-English detail lines under the headline. */
  lines: string[];
  /** Where to look next. */
  links: { to: string; label: string }[];
}

const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`;

const AUDIO_TIPS =
  "Check the recording is 48 kHz mono, was captured with echo cancellation, noise suppression and auto gain turned off, and is loud enough.";

/** Turn what the backend did with an audio upload into something a person can act on. */
export function explainIngest(r: RfAudioIngestResult): Explanation {
  const messages = r.events.filter((e) => e.kind === "quick_message").length;
  const incidents = r.events.filter((e) => e.kind === "incident_report").length;
  const beacons = r.events.filter((e) => e.kind === "beacon").length;
  const saved = r.events.length;

  const extra: string[] = [];
  if (r.ignored_non_s247 > 0) {
    extra.push(
      `${plural(r.ignored_non_s247, "frame was", "frames were")} from a different AX.25 source (not S247) and ${r.ignored_non_s247 === 1 ? "was" : "were"} dropped.`,
    );
  }
  if (r.deduped_echoes > 0) {
    extra.push(
      `${plural(r.deduped_echoes, "message or beacon")} repeated within about 15 seconds and ${r.deduped_echoes === 1 ? "was" : "were"} treated as an echo, not saved again.`,
    );
  }
  if (r.deduped_incidents > 0) {
    extra.push(
      `${plural(r.deduped_incidents, "incident report")} matched an existing report and ${r.deduped_incidents === 1 ? "was" : "were"} not duplicated.`,
    );
  }
  if (r.auto_notes > 0) {
    extra.push(`${plural(r.auto_notes, "ACK")} matched an incident, and a note was added to it.`);
  }

  if (r.decoded_frames === 0) {
    return {
      tone: "warning",
      headline: "No packet was heard in this audio",
      lines: [AUDIO_TIPS, ...extra],
      links: [],
    };
  }

  if (saved > 0) {
    const parts = [
      messages ? plural(messages, "message") : null,
      incidents ? plural(incidents, "incident report") : null,
      beacons ? plural(beacons, "beacon") : null,
    ].filter((p): p is string => p !== null);
    const links: Explanation["links"] = [];
    if (messages || incidents) links.push({ to: "/channels", label: "Open Channels" });
    if (incidents) links.push({ to: "/incidents", label: "Open Incidents" });
    if (beacons || incidents) links.push({ to: "/map", label: "Open Map" });
    return { tone: "success", headline: `Saved ${parts.join(", ")}`, lines: extra, links };
  }

  if (r.ignored_non_s247 >= r.decoded_frames) {
    return {
      tone: "warning",
      headline: "Packets were heard but all were dropped",
      lines: [
        "SAFER 247 only accepts frames whose AX.25 source is S247. Everything else is ignored before it reaches the database.",
        ...extra.slice(1),
      ],
      links: [],
    };
  }

  if (r.deduped_echoes + r.deduped_incidents > 0) {
    return {
      tone: "info",
      headline: "Already saved, so nothing new was added",
      lines: ["This audio was decoded before. To test again, use a different recording or a new report ID.", ...extra],
      links: [{ to: "/channels", label: "Open Channels" }],
    };
  }

  return {
    tone: "warning",
    headline: "Packets were decoded but nothing was saved",
    lines: ["The frames did not contain a SAFER 247 tag the backend could use.", ...extra],
    links: [],
  };
}

/** Explain a failed upload. */
export function explainError(err: unknown): Explanation {
  if (err instanceof ApiClientError) {
    if (err.code === "RF_GATEWAY_OFFLINE") {
      return {
        tone: "error",
        headline: "RF Gateway is offline",
        lines: [
          "The backend could not reach the rf-gateway container, so nothing was decoded or saved.",
          "Start the container, wait for the status above to turn Online, then try again.",
        ],
        links: [],
      };
    }
    if (err.status === 422) {
      return { tone: "error", headline: "The audio was not accepted", lines: [err.message], links: [] };
    }
    return { tone: "error", headline: "The upload failed", lines: [err.message], links: [] };
  }
  return {
    tone: "error",
    headline: "Could not reach the server",
    lines: ["Check that the backend is running, then try again."],
    links: [],
  };
}
