import {
  FileText,
  LayoutDashboard,
  Map,
  MapPinned,
  MessageSquare,
  MessagesSquare,
  Radio,
  Settings,
  ShieldAlert,
  Tags,
  UserCog,
  Users,
  type LucideIcon,
} from "lucide-react";
import type { Role } from "@/types/api";

export interface NavItem {
  to: string;
  label: string;
  icon: LucideIcon;
  end?: boolean;
}

export interface NavGroup {
  heading: string;
  /** Omit for groups visible to every signed-in role. */
  role?: Role;
  items: NavItem[];
}

export const NAV_GROUPS: NavGroup[] = [
  {
    heading: "Operations",
    items: [
      { to: "/", label: "Dashboard", icon: LayoutDashboard, end: true },
      { to: "/incidents", label: "Incidents", icon: ShieldAlert },
      { to: "/map", label: "Map", icon: Map },
      { to: "/responders", label: "Responders", icon: Users },
      { to: "/channels", label: "Channels", icon: MessagesSquare },
      { to: "/messaging", label: "Messaging", icon: MessageSquare },
      { to: "/templates", label: "Templates", icon: FileText },
      { to: "/rf-gateway", label: "RF Gateway", icon: Radio },
    ],
  },
  {
    heading: "Administration",
    role: "admin",
    items: [
      { to: "/admin/users", label: "Users", icon: UserCog },
      { to: "/admin/barangays", label: "Barangays", icon: MapPinned },
      { to: "/admin/incident-types", label: "Incident Types", icon: Tags },
    ],
  },
  {
    heading: "Account",
    items: [{ to: "/settings", label: "Settings", icon: Settings }],
  },
];
