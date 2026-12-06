import { LogOut } from "lucide-react";
import { useAuth } from "@/auth/context";
import { Avatar, AvatarFallback } from "@/components/ui/avatar";
import { Button } from "@/components/ui/button";
import { SidebarMenu, SidebarMenuButton, SidebarMenuItem } from "@/components/ui/sidebar";

/** User identity + inline Log Out button pinned to the bottom of the sidebar. */
export function NavUser() {
  const { user, logout } = useAuth();
  if (!user) return null;

  const initials = user.full_name
    .split(/\s+/)
    .map((p) => p[0] ?? "")
    .slice(0, 2)
    .join("")
    .toUpperCase();

  return (
    <SidebarMenu>
      <SidebarMenuItem>
        <div className="flex items-center gap-2 px-1 py-1 group-data-[collapsible=icon]:hidden">
          <Avatar className="size-8 shrink-0 rounded-lg">
            <AvatarFallback className="rounded-lg bg-primary-soft text-on-primary-soft">
              {initials}
            </AvatarFallback>
          </Avatar>
          <div className="grid min-w-0 flex-1 text-left text-sm leading-tight">
            <span className="truncate font-medium">{user.full_name}</span>
            <span className="tabular truncate text-xs text-muted-foreground">
              {user.username} · {user.role}
            </span>
          </div>
          <Button
            type="button"
            variant="ghost"
            size="icon-sm"
            onClick={logout}
            aria-label="Log Out"
            title="Log Out"
            className="shrink-0 text-sidebar-foreground/80 hover:bg-sidebar-accent hover:text-sidebar-accent-foreground"
          >
            <LogOut className="size-4" />
          </Button>
        </div>

        <SidebarMenuButton
          tooltip="Log Out"
          onClick={logout}
          aria-label="Log Out"
          className="hidden group-data-[collapsible=icon]:flex"
        >
          <LogOut />
          <span>Log Out</span>
        </SidebarMenuButton>
      </SidebarMenuItem>
    </SidebarMenu>
  );
}
