import { Badge } from "@/components/ui/badge";
import type { Responder } from "@/types/api";

/** `Unregistered Call Sign` (amber) and `Inactive` (grey) chips; registered + active shows nothing extra. */
export function ResponderBadges({ r }: { r: Pick<Responder, "is_registered" | "is_active"> }) {
  return (
    <span className="inline-flex flex-wrap items-center gap-1">
      {!r.is_registered && (
        <Badge variant="outline" className="border-transparent bg-warning-soft text-on-warning-soft">
          Unregistered Call Sign
        </Badge>
      )}
      {!r.is_active && (
        <Badge variant="outline" className="border-border bg-muted text-muted-foreground">
          Inactive
        </Badge>
      )}
      {r.is_registered && r.is_active && (
        <Badge variant="outline" className="border-transparent bg-success-soft text-on-success-soft">
          Active
        </Badge>
      )}
    </span>
  );
}
