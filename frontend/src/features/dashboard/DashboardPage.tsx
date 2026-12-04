import { Link } from "react-router-dom";
import { Bar, BarChart, CartesianGrid, XAxis, YAxis } from "recharts";
import { StatusBadge } from "@/components/StatusBadge";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import {
  ChartContainer,
  ChartTooltip,
  ChartTooltipContent,
  type ChartConfig,
} from "@/components/ui/chart";
import { Skeleton } from "@/components/ui/skeleton";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import { useApi } from "@/hooks/use-api";
import { formatDateTime, timeAgo } from "@/lib/format";
import { cn } from "@/lib/utils";
import type { DashboardSummary, IncidentReport, RfGatewayStatus } from "@/types/api";

const chartConfig = {
  count: { label: "Incidents", color: "var(--color-primary)" },
} satisfies ChartConfig;

const RF_LABEL: Record<RfGatewayStatus, { text: string; dot: string }> = {
  connected: { text: "Connected", dot: "bg-success" },
  degraded: { text: "Degraded", dot: "bg-warning" },
  offline: { text: "Offline", dot: "bg-destructive" },
};

function typeLabel(i: IncidentReport): string {
  if (i.incident_type_name) return i.incident_type_name;
  return `Unlisted: ${i.raw_incident_type_name ?? "Unknown"}`;
}

function Kpi({
  label,
  value,
  hint,
  accent,
}: {
  label: string;
  value: React.ReactNode;
  hint?: string;
  accent?: boolean;
}) {
  return (
    <Card size="sm">
      <CardContent className="flex flex-col gap-1">
        <span className="text-xs font-medium text-muted-foreground">{label}</span>
        <span className={cn("tabular text-2xl font-bold leading-none", accent && "text-primary")}>{value}</span>
        {hint && <span className="tabular text-xs text-muted-foreground">{hint}</span>}
      </CardContent>
    </Card>
  );
}

function DashboardSkeleton() {
  return (
    <div className="flex flex-col gap-4" aria-busy="true" aria-label="Loading dashboard">
      <div className="grid grid-cols-2 gap-3 lg:grid-cols-3 xl:grid-cols-6">
        {Array.from({ length: 6 }).map((_, i) => (
          <Skeleton key={i} className="h-24" />
        ))}
      </div>
      <Skeleton className="h-72" />
      <Skeleton className="h-64" />
    </div>
  );
}

export default function DashboardPage() {
  const { data, error, loading, reload } = useApi<DashboardSummary>("/dashboard/summary");

  return (
    <div className="flex flex-col gap-4">
      <div className="flex items-center justify-between gap-2">
        <h1 className="text-2xl font-bold tracking-tight">Operations Dashboard</h1>
        <Button variant="outline" size="sm" onClick={reload} disabled={loading}>
          Refresh
        </Button>
      </div>

      {loading && !data && <DashboardSkeleton />}

      {error && (
        <Card role="alert">
          <CardHeader>
            <CardTitle>Could Not Load Dashboard</CardTitle>
            <CardDescription>{error.message}</CardDescription>
          </CardHeader>
          <CardContent>
            <Button onClick={reload}>Retry</Button>
          </CardContent>
        </Card>
      )}

      {data && <DashboardBody data={data} />}
    </div>
  );
}

function DashboardBody({ data }: { data: DashboardSummary }) {
  const rf = RF_LABEL[data.rf_gateway_status];
  const maxType = Math.max(1, ...data.by_type.map((t) => t.count));

  return (
    <>
      <section aria-label="Key figures" className="grid grid-cols-2 gap-3 lg:grid-cols-3 xl:grid-cols-6">
        <Kpi label="Open" value={data.open_incidents} accent={data.open_incidents > 0} hint="Awaiting dispatch" />
        <Kpi label="Dispatched" value={data.dispatched_incidents} hint="Responder assigned" />
        <Kpi label="Resolved" value={data.resolved_incidents} />
        <Kpi label="Dismissed" value={data.dismissed_incidents} />
        <Kpi
          label="Registered Responders"
          value={data.registered_responders}
          hint={`${data.active_responders} active · ${data.unregistered_responders} unregistered`}
        />
        <Kpi
          label="RF Gateway"
          value={
            <span className="flex items-center gap-2 font-sans text-lg font-semibold">
              <span aria-hidden className={cn("size-2.5 rounded-full", rf.dot)} />
              {rf.text}
            </span>
          }
        />
      </section>

      <div className="grid gap-4 lg:grid-cols-3">
        <Card className="lg:col-span-2">
          <CardHeader>
            <CardTitle>Incidents, Last 14 Days</CardTitle>
            <CardDescription>
              <span className="tabular">{data.total_incidents}</span> total on record
            </CardDescription>
          </CardHeader>
          <CardContent>
            <ChartContainer config={chartConfig} className="h-56 w-full">
              <BarChart data={data.timeline_daily} margin={{ left: -16, right: 4 }}>
                <CartesianGrid vertical={false} />
                <XAxis
                  dataKey="date"
                  tickLine={false}
                  axisLine={false}
                  tickMargin={8}
                  tickFormatter={(d: string) => d.slice(8)}
                />
                <YAxis allowDecimals={false} tickLine={false} axisLine={false} width={40} />
                <ChartTooltip content={<ChartTooltipContent />} />
                <Bar dataKey="count" fill="var(--color-count)" radius={[4, 4, 0, 0]} />
              </BarChart>
            </ChartContainer>
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <CardTitle>By Incident Type</CardTitle>
          </CardHeader>
          <CardContent>
            {data.by_type.length === 0 ? (
              <p className="text-muted-foreground">No incidents yet.</p>
            ) : (
              <ul className="flex flex-col gap-3">
                {data.by_type.map((t) => (
                  <li key={t.name}>
                    <div className="mb-1 flex items-center justify-between text-xs">
                      <span className="font-medium">{t.name}</span>
                      <span className="tabular text-muted-foreground">{t.count}</span>
                    </div>
                    <div className="h-1.5 rounded-full bg-muted" aria-hidden>
                      <div
                        className="h-full rounded-full"
                        style={{ width: `${(t.count / maxType) * 100}%`, backgroundColor: t.color_hex }}
                      />
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </CardContent>
        </Card>
      </div>

      <Card>
        <CardHeader className="flex flex-row items-center justify-between">
          <CardTitle>Recent Incidents</CardTitle>
          <Button variant="ghost" size="sm" render={<Link to="/incidents" />}>
            View All
          </Button>
        </CardHeader>
        <CardContent>
          {data.recent_incidents.length === 0 ? (
            <p className="text-muted-foreground">No incidents reported yet.</p>
          ) : (
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>Report</TableHead>
                  <TableHead>Type</TableHead>
                  <TableHead className="hidden sm:table-cell">Barangay</TableHead>
                  <TableHead>Status</TableHead>
                  <TableHead className="hidden md:table-cell">Assigned</TableHead>
                  <TableHead className="text-right">Reported</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {data.recent_incidents.map((i) => (
                  <TableRow key={i.id}>
                    <TableCell className="tabular font-medium">
                      <Link to={`/incidents/${i.id}`} className="text-primary hover:underline">
                        {i.report_code}
                      </Link>
                    </TableCell>
                    <TableCell>
                      {i.is_unlisted_type ? (
                        <Badge variant="outline" className="border-transparent bg-warning-soft text-on-warning-soft">
                          {typeLabel(i)}
                        </Badge>
                      ) : (
                        <span className="inline-flex items-center gap-1.5">
                          <span
                            aria-hidden
                            className="size-2 rounded-full"
                            style={{ backgroundColor: i.incident_type_color ?? "#64748B" }}
                          />
                          {typeLabel(i)}
                        </span>
                      )}
                    </TableCell>
                    <TableCell className="hidden sm:table-cell">{i.barangay_name ?? "—"}</TableCell>
                    <TableCell>
                      <StatusBadge status={i.status} />
                    </TableCell>
                    <TableCell className="tabular hidden md:table-cell">
                      {i.assigned_responder_call_sign ?? "—"}
                    </TableCell>
                    <TableCell className="tabular text-right" title={formatDateTime(i.reported_at)}>
                      {timeAgo(i.reported_at)}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          )}
        </CardContent>
      </Card>
    </>
  );
}
