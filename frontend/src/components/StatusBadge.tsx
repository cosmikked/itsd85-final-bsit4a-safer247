import { Badge } from "@/components/ui/badge";
import { cn } from "@/lib/utils";
import type { IncidentStatus } from "@/types/api";

// Slate semantics: open = critical (crimson), dispatched = in progress (amber),
// resolved = success (green), dismissed = neutral.
const STYLES: Record<IncidentStatus, string> = {
  open: "border-transparent bg-primary-soft text-on-primary-soft",
  dispatched: "border-transparent bg-warning-soft text-on-warning-soft",
  resolved: "border-transparent bg-success-soft text-on-success-soft",
  dismissed: "border-border bg-muted text-muted-foreground",
};

const LABELS: Record<IncidentStatus, string> = {
  open: "Open",
  dispatched: "Dispatched",
  resolved: "Resolved",
  dismissed: "Dismissed",
};

export function StatusBadge({ status, className }: { status: IncidentStatus; className?: string }) {
  return (
    <Badge variant="outline" className={cn(STYLES[status], className)}>
      {LABELS[status]}
    </Badge>
  );
}
