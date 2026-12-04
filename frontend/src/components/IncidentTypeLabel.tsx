import { Badge } from "@/components/ui/badge";
import type { IncidentReport } from "@/types/api";

/** Colour dot + type name, or an amber `Unlisted: <name>` badge for unmatched RF types. */
export function IncidentTypeLabel({ incident }: { incident: IncidentReport }) {
  if (incident.is_unlisted_type || !incident.incident_type_name) {
    return (
      <Badge variant="outline" className="border-transparent bg-warning-soft text-on-warning-soft">
        Unlisted: {incident.raw_incident_type_name ?? "Unknown"}
      </Badge>
    );
  }
  return (
    <span className="inline-flex items-center gap-1.5">
      <span
        aria-hidden
        className="size-2 shrink-0 rounded-full"
        style={{ backgroundColor: incident.incident_type_color ?? "#64748B" }}
      />
      {incident.incident_type_name}
    </span>
  );
}
