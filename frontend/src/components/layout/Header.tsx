import { LiveStatus } from "@/components/layout/LiveStatus";
import { MicStatus } from "@/components/layout/MicStatus";
import { Separator } from "@/components/ui/separator";
import { SidebarTrigger } from "@/components/ui/sidebar";

export function Header() {
  return (
    <header className="flex h-14 shrink-0 items-center gap-2 border-b bg-card px-4">
      <SidebarTrigger aria-label="Toggle sidebar" className="-ml-1" />
      <Separator orientation="vertical" className="mr-2 data-vertical:h-4" />
      <div id="rf-status-slot" className="flex flex-1 items-center">
        <MicStatus />
      </div>
      <LiveStatus />
    </header>
  );
}
