import { useAuth } from "@/auth/context";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";

export default function SettingsPage() {
  const { user } = useAuth();
  if (!user) return null;
  const rows: [string, string][] = [
    ["Full name", user.full_name],
    ["Username", user.username],
    ["Created", new Date(user.created_at).toLocaleString("en-PH", { timeZone: "Asia/Manila" })],
  ];
  return (
    <div className="flex max-w-xl flex-col gap-4">
      <h1 className="text-2xl font-bold tracking-tight">Settings</h1>
      <Card>
        <CardHeader>
          <CardTitle>Your Account</CardTitle>
        </CardHeader>
        <CardContent>
          <dl className="grid grid-cols-[8rem_1fr] gap-y-2">
            {rows.map(([k, v]) => (
              <div key={k} className="contents">
                <dt className="text-muted-foreground">{k}</dt>
                <dd className={k === "Full name" ? "" : "tabular"}>{v}</dd>
              </div>
            ))}
            <dt className="text-muted-foreground">Role</dt>
            <dd>
              <Badge variant={user.role === "admin" ? "default" : "secondary"}>{user.role}</Badge>
            </dd>
          </dl>
        </CardContent>
      </Card>
    </div>
  );
}
