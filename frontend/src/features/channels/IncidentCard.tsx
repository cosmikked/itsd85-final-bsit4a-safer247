import { Link } from "react-router-dom";
import { ArrowUpRight } from "lucide-react";
import { IncidentTypeLabel } from "@/components/IncidentTypeLabel";
import { StatusBadge } from "@/components/StatusBadge";
import { Badge } from "@/components/ui/badge";
import { formatHm } from "@/lib/format";
import type { IncidentReport } from "@/types/api";

/** An incident report shown inline in the channel. Dispatch and closing stay on the detail page. */
export function IncidentCard({ incident }: { incident: IncidentReport }) {
  const color = incident.incident_type_color ?? "#64748B";
  return (
    <article
      aria-label={`Incident report ${incident.report_code}`}
      className="ml-9 flex max-w-md flex-col gap-2 rounded-lg border border-l-4 bg-card p-3 text-sm"
      style={{ borderLeftColor: incident.is_unlisted_type ? "#64748B" : color }}
    >
      <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
        <span className="text-[11px] font-semibold tracking-[0.3px] text-muted-foreground uppercase">Incident Report</span>
        <span className="tabular font-semibold">{incident.report_code}</span>
        <StatusBadge status={incident.status} />
        <span className="tabular ml-auto text-xs text-muted-foreground">{formatHm(incident.reported_at)}</span>
      </div>

      <div className="font-medium">
        <IncidentTypeLabel incident={incident} />
      </div>

      <p className="line-clamp-2 break-words text-muted-foreground">{incident.details}</p>

      <div className="flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-muted-foreground">
        <span className="tabular">{incident.reporter_call_sign ?? "HQ (manual)"}</span>
        {incident.reporter_is_registered === false && (
          <Badge variant="outline" className="border-transparent bg-warning-soft text-on-warning-soft">
            Unregistered
          </Badge>
        )}
        <span>· {incident.barangay_name ?? "No barangay"}</span>
        {incident.assigned_responder_call_sign && <span className="tabular">· {incident.assigned_responder_call_sign}</span>}
      </div>

      <Link
        to={`/incidents/${incident.id}`}
        className="inline-flex w-fit items-center gap-1 text-xs font-medium text-primary hover:underline"
      >
        Open Incident
        <ArrowUpRight aria-hidden className="size-3.5" />
      </Link>
    </article>
  );
}
