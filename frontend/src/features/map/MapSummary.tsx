import { ChevronDown, ExternalLink } from "lucide-react";
import { Link } from "react-router-dom";
import { StatusBadge } from "@/components/StatusBadge";
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from "@/components/ui/collapsible";
import { timeAgo } from "@/lib/format";
import type { MapFocus } from "@/features/map/MapView";
import type { IncidentReport, TrackedResponder } from "@/types/api";

const LIST_LIMIT = 100;

interface Props {
  incidents: IncidentReport[];
  responders: TrackedResponder[];
  showIncidents: boolean;
  showResponders: boolean;
  onFocus: (f: Omit<MapFocus, "nonce">) => void;
}

/** Text alternative to the map: counts plus a list where every entry links to its detail page. */
export function MapSummary({ incidents, responders, showIncidents, showResponders, onFocus }: Props) {
  const parts = [
    showIncidents ? `${incidents.length} incident${incidents.length === 1 ? "" : "s"}` : null,
    showResponders ? `${responders.length} unit${responders.length === 1 ? "" : "s"}` : null,
  ].filter(Boolean);

  return (
    <div className="flex flex-col gap-2">
      <p className="tabular text-sm font-medium" aria-live="polite">
        Showing {parts.length ? parts.join(" · ") : "nothing (both layers are off)"}
      </p>
      <Collapsible>
        <CollapsibleTrigger className="group flex items-center gap-1 text-xs font-medium text-primary hover:underline">
          <ChevronDown aria-hidden className="size-3.5 transition-transform group-aria-expanded:rotate-180" />
          List view
        </CollapsibleTrigger>
        <CollapsibleContent>
          <div className="mt-2 flex max-h-72 flex-col gap-3 overflow-y-auto pr-1">
            {showIncidents && (
              <section aria-label="Incidents on the map">
                <h3 className="mb-1 text-[11px] font-semibold tracking-[0.3px] text-muted-foreground uppercase">Incidents</h3>
                {incidents.length === 0 ? (
                  <p className="text-xs text-muted-foreground">None match these filters.</p>
                ) : (
                  <ul className="flex flex-col">
                    {incidents.slice(0, LIST_LIMIT).map((i) => (
                      <li key={i.id} className="flex items-center gap-1 border-b py-1 last:border-0">
                        <button
                          type="button"
                          className="flex min-w-0 flex-1 flex-wrap items-center gap-x-2 rounded-sm px-1 py-0.5 text-left hover:bg-muted"
                          onClick={() => onFocus({ kind: "incident", id: i.id })}
                        >
                          <span className="tabular text-xs font-semibold">{i.report_code}</span>
                          <StatusBadge status={i.status} />
                          <span className="truncate text-xs text-muted-foreground">
                            {i.incident_type_name ?? `Unlisted: ${i.raw_incident_type_name ?? "Unknown"}`}
                          </span>
                        </button>
                        <Link
                          to={`/incidents/${i.id}`}
                          aria-label={`Open incident ${i.report_code}`}
                          className="rounded-sm p-1 text-muted-foreground hover:bg-muted hover:text-foreground"
                        >
                          <ExternalLink className="size-3.5" />
                        </Link>
                      </li>
                    ))}
                  </ul>
                )}
                {incidents.length > LIST_LIMIT && (
                  <p className="mt-1 text-xs text-muted-foreground">+{incidents.length - LIST_LIMIT} more not listed.</p>
                )}
              </section>
            )}
            {showResponders && (
              <section aria-label="Responders on the map">
                <h3 className="mb-1 text-[11px] font-semibold tracking-[0.3px] text-muted-foreground uppercase">Responders</h3>
                {responders.length === 0 ? (
                  <p className="text-xs text-muted-foreground">None match these filters.</p>
                ) : (
                  <ul className="flex flex-col">
                    {responders.map((r) => (
                      <li key={r.id} className="flex items-center gap-1 border-b py-1 last:border-0">
                        <button
                          type="button"
                          className="flex min-w-0 flex-1 flex-wrap items-center gap-x-2 rounded-sm px-1 py-0.5 text-left hover:bg-muted"
                          onClick={() => onFocus({ kind: "responder", id: r.id })}
                        >
                          <span className="tabular text-xs font-semibold">{r.call_sign}</span>
                          <span className="truncate text-xs text-muted-foreground">
                            {r.team_type} · seen {r.last_seen_at ? timeAgo(r.last_seen_at) : "never"}
                          </span>
                        </button>
                        <Link
                          to={`/responders/${r.id}`}
                          aria-label={`Open responder ${r.call_sign}`}
                          className="rounded-sm p-1 text-muted-foreground hover:bg-muted hover:text-foreground"
                        >
                          <ExternalLink className="size-3.5" />
                        </Link>
                      </li>
                    ))}
                  </ul>
                )}
              </section>
            )}
          </div>
        </CollapsibleContent>
      </Collapsible>
    </div>
  );
}
