import { useEvents } from "@/events/context";
import type { StreamStatus } from "@/lib/sse";

const COPY: Record<StreamStatus, { label: string; dot: string }> = {
  open: { label: "Live", dot: "bg-success" },
  connecting: { label: "Connecting…", dot: "bg-warning" },
  reconnecting: { label: "Reconnecting…", dot: "bg-warning" },
};

/** Header pill showing whether the live event stream is connected. */
export function LiveStatus() {
  const { status } = useEvents();
  const { label, dot } = COPY[status];
  return (
    <span role="status" className="flex items-center gap-1.5 text-xs font-medium text-muted-foreground">
      <span aria-hidden className={`size-2 rounded-full ${dot} ${status === "open" ? "" : "animate-pulse"}`} />
      <span className="hidden sm:inline">{label}</span>
      <span className="sr-only sm:hidden">{label}</span>
    </span>
  );
}
