import { Badge } from "@/components/ui/badge";
import { cn } from "@/lib/utils";
import type { Message, TransmissionStatus } from "@/types/api";

const STYLES: Record<TransmissionStatus, { label: string; cls: string }> = {
  received: { label: "Received", cls: "border-border bg-muted text-foreground" },
  queued: { label: "Queued", cls: "border-transparent bg-warning-soft text-on-warning-soft" },
  preparing: { label: "Preparing", cls: "border-transparent bg-warning-soft text-on-warning-soft" },
  sending: { label: "Sending", cls: "border-transparent bg-warning-soft text-on-warning-soft" },
  audio_complete: { label: "Sent", cls: "border-transparent bg-success-soft text-on-success-soft" },
  failed: { label: "Failed", cls: "border-transparent bg-danger-soft text-on-danger-soft" },
  canceled: { label: "Canceled", cls: "border-border bg-muted text-muted-foreground" },
};

export function TxStatusBadge({ status }: { status: Message["transmission_status"] }) {
  const s = STYLES[status];
  return (
    <Badge variant="outline" className={cn(s.cls)}>
      {s.label}
    </Badge>
  );
}
