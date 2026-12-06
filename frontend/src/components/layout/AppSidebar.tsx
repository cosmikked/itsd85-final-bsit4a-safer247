import { NavLink, useLocation } from "react-router-dom";
import { useAuth } from "@/auth/context";
import { useEvents } from "@/events/context";
import { NAV_GROUPS } from "@/components/layout/nav";
import { NavUser } from "@/components/layout/NavUser";
import {
  Sidebar,
  SidebarContent,
  SidebarFooter,
  SidebarGroup,
  SidebarGroupContent,
  SidebarGroupLabel,
  SidebarHeader,
  SidebarMenu,
  SidebarMenuBadge,
  SidebarMenuButton,
  SidebarMenuItem,
  SidebarRail,
} from "@/components/ui/sidebar";

export function AppSidebar() {
  const { user } = useAuth();
  const { pathname } = useLocation();
  const { unread } = useEvents();

  return (
    <Sidebar collapsible="icon">
      <SidebarHeader>
        <div className="flex h-10 items-center gap-2 px-2">
          <span aria-hidden className="size-2.5 shrink-0 rounded-full bg-primary" />
          <span className="truncate text-[15px] font-semibold tracking-tight group-data-[collapsible=icon]:hidden">
            SAFER 247
          </span>
        </div>
      </SidebarHeader>

      <SidebarContent>
        {NAV_GROUPS.filter((g) => !g.role || g.role === user?.role).map((group) => (
          <SidebarGroup key={group.heading}>
            <SidebarGroupLabel>{group.heading}</SidebarGroupLabel>
            <SidebarGroupContent>
              <SidebarMenu>
                {group.items.map(({ to, label, icon: Icon, end }) => (
                  <SidebarMenuItem key={to}>
                    <SidebarMenuButton
                      tooltip={label}
                      isActive={end ? pathname === to : pathname.startsWith(to)}
                      render={<NavLink to={to} end={end ?? false} />}
                    >
                      <Icon />
                      <span>{label}</span>
                    </SidebarMenuButton>
                    {to === "/channels" && unread > 0 && (
                      <SidebarMenuBadge className="tabular bg-primary text-primary-foreground">
                        <span aria-hidden>{unread > 99 ? "99+" : unread}</span>
                        <span className="sr-only">{unread} new</span>
                      </SidebarMenuBadge>
                    )}
                  </SidebarMenuItem>
                ))}
              </SidebarMenu>
            </SidebarGroupContent>
          </SidebarGroup>
        ))}
      </SidebarContent>

      <SidebarFooter>
        <NavUser />
      </SidebarFooter>
      <SidebarRail />
    </Sidebar>
  );
}
