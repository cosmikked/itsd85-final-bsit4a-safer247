import { NavLink, useLocation } from "react-router-dom";
import iconUrl from "@/assets/safer247-icon.svg";
import lockupUrl from "@/assets/safer247-lockup-light.svg";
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
        <div className="flex h-10 items-center px-1.5 group-data-[collapsible=icon]:justify-center group-data-[collapsible=icon]:px-0">
          <img
            src={lockupUrl}
            alt="SAFER 247"
            className="h-7 w-auto select-none group-data-[collapsible=icon]:hidden"
          />
          <img
            src={iconUrl}
            alt="SAFER 247"
            className="hidden size-7 shrink-0 select-none group-data-[collapsible=icon]:block"
          />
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
