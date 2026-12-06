import { createBrowserRouter, Navigate } from "react-router-dom";
import { RequireAuth, RequireRole } from "@/auth/guards";
import { AppShell } from "@/components/layout/AppShell";
import UsersPage from "@/features/admin/users/UsersPage";
import DashboardPage from "@/features/dashboard/DashboardPage";
import IncidentDetailPage from "@/features/incidents/detail/IncidentDetailPage";
import EditIncidentPage from "@/features/incidents/form/EditIncidentPage";
import NewIncidentPage from "@/features/incidents/form/NewIncidentPage";
import IncidentsPage from "@/features/incidents/IncidentsPage";
import MapPage from "@/features/map/MapPage";
import ChannelsPage from "@/features/channels/ChannelsPage";
import TemplatesPage from "@/features/templates/TemplatesPage";
import RfGatewayPage from "@/features/rfgateway/RfGatewayPage";
import ResponderDetailPage from "@/features/responders/ResponderDetailPage";
import ResponderDirectoryPage from "@/features/responders/ResponderDirectoryPage";
import ComingSoon from "@/pages/ComingSoon";
import LoginPage from "@/pages/LoginPage";
import SettingsPage from "@/pages/SettingsPage";

// Screens still to build (see BUILD_PHASES.md Phase 4) point at <ComingSoon />.

export const router = createBrowserRouter([
  { path: "/login", element: <LoginPage /> },
  {
    element: <RequireAuth />,
    children: [
      {
        element: <AppShell />,
        children: [
          { path: "/", element: <DashboardPage /> },
          { path: "/map", element: <MapPage /> },
          { path: "/channels", element: <ChannelsPage /> },
          { path: "/rf-gateway", element: <RfGatewayPage /> },
          { path: "/templates", element: <TemplatesPage /> },
          { path: "/messaging", element: <Navigate to="/channels" replace /> },
          { path: "/responders", element: <ResponderDirectoryPage /> },
          { path: "/responders/:id", element: <ResponderDetailPage /> },
          { path: "/incidents", element: <IncidentsPage /> },
          { path: "/incidents/new", element: <NewIncidentPage /> },
          { path: "/incidents/:id/edit", element: <EditIncidentPage /> },
          { path: "/incidents/:id", element: <IncidentDetailPage /> },
          { path: "/settings", element: <SettingsPage /> },
          {
            element: <RequireRole role="admin" />,
            children: [
              { path: "/admin/users", element: <UsersPage /> },
              // Still to build: Barangays and Incident Types.
              ...["/admin/barangays", "/admin/incident-types"].map((path) => ({
                path,
                element: <ComingSoon />,
              })),
            ],
          },
          { path: "*", element: <ComingSoon /> },
        ],
      },
    ],
  },
]);
