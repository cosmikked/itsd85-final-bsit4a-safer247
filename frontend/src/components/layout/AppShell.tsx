import { Outlet } from "react-router-dom";
import { EventsProvider } from "@/events/EventsProvider";
import { MicProvider } from "@/mic/MicProvider";
import { AppSidebar } from "@/components/layout/AppSidebar";
import { Header } from "@/components/layout/Header";
import { SidebarInset, SidebarProvider } from "@/components/ui/sidebar";
import { Toaster } from "@/components/ui/sonner";
import { TooltipProvider } from "@/components/ui/tooltip";

export function AppShell() {
  return (
    <EventsProvider>
      <MicProvider>
        <TooltipProvider>
          <SidebarProvider>
            <AppSidebar />
            {/* min-w-0: wide content must wrap or scroll inside the page, never widen it past the sidebar. */}
            <SidebarInset className="min-w-0">
              <Header />
              <main className="min-w-0 flex-1 p-4 sm:p-6 lg:p-8">
                <Outlet />
              </main>
            </SidebarInset>
          </SidebarProvider>
          <Toaster />
        </TooltipProvider>
      </MicProvider>
    </EventsProvider>
  );
}
