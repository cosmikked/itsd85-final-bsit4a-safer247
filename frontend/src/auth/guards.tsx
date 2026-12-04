import { Navigate, Outlet, useLocation } from "react-router-dom";
import { useAuth } from "@/auth/context";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import type { Role } from "@/types/api";

export function RequireAuth() {
  const { status } = useAuth();
  const location = useLocation();
  if (status === "loading") {
    return (
      <p role="status" className="p-8 text-muted-foreground">
        Loading session…
      </p>
    );
  }
  if (status === "anon") return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  return <Outlet />;
}

/** Shows a 403 panel (not a silent redirect) so the role rule is visible. */
export function RequireRole({ role }: { role: Role }) {
  const { user } = useAuth();
  if (user?.role !== role) {
    return (
      <Card role="alert">
        <CardHeader>
          <CardTitle>403 — Not Permitted</CardTitle>
        </CardHeader>
        <CardContent className="text-muted-foreground">This section requires the {role} role.</CardContent>
      </Card>
    );
  }
  return <Outlet />;
}
