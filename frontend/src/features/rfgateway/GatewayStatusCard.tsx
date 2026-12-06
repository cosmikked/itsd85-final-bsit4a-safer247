import { RefreshCw } from "lucide-react";
import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { useGatewayStatus } from "@/features/channels/useGatewayStatus";
import { useApi } from "@/hooks/use-api";
import { formatTime } from "@/lib/format";
import type { RfStatus } from "@/types/api";

const POLL_MS = 10_000;

const BADGE = {
  connected: { label: "Online", cls: "border-transparent bg-success-soft text-on-success-soft" },
  degraded: { label: "Degraded", cls: "border-transparent bg-warning-soft text-on-warning-soft" },
  offline: { label: "Offline", cls: "border-transparent bg-danger-soft text-on-danger-soft" },
  unknown: { label: "Unknown", cls: "border-border bg-muted text-muted-foreground" },
} as const;

function Row({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="flex items-baseline justify-between gap-4 border-b py-2 last:border-0">
      <dt className="text-sm text-muted-foreground">{label}</dt>
      <dd className="tabular text-right text-sm font-medium">{children}</dd>
    </div>
  );
}

/** Live health of the rf-gateway container (Direwolf + KISS) and the queued-message count. */
export function GatewayStatusCard() {
  const detail = useApi<RfStatus>("/rf/status");
  const health = useGatewayStatus();
  const [checkedAt, setCheckedAt] = useState<string | null>(null);

  useEffect(() => {
    const t = window.setInterval(detail.reload, POLL_MS);
    return () => window.clearInterval(t);
  }, [detail.reload]);

  useEffect(() => {
    if (detail.data) setCheckedAt(new Date().toISOString());
  }, [detail.data]);

  const badge = BADGE[health.status];
  const offline = health.status === "offline";

  return (
    <Card>
      <CardHeader>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <CardTitle>RF Gateway</CardTitle>
          <Badge variant="outline" className={badge.cls}>
            {badge.label}
          </Badge>
        </div>
        <CardDescription>The Direwolf radio modem that turns audio into packets and packets into audio.</CardDescription>
      </CardHeader>
      <CardContent className="flex flex-col gap-4">
        {detail.loading && !detail.data ? (
          <Skeleton className="h-24 w-full" />
        ) : (
          <dl>
            <Row label="Direwolf modem">{detail.data ? (detail.data.direwolf_running ? "Running" : "Not running") : "—"}</Row>
            <Row label="KISS link">{detail.data?.kiss_status ?? "—"}</Row>
            <Row label="Queued messages">{health.queued}</Row>
            <Row label="Last checked">{checkedAt ? formatTime(checkedAt) : "—"}</Row>
          </dl>
        )}

        {offline && (
          <p role="status" className="rounded-md border bg-danger-soft p-3 text-sm text-on-danger-soft">
            The gateway is unreachable. Messages you send are saved as queued instead of being lost. When it is back, open{" "}
            <Link to="/channels" className="font-medium underline">
              Channels
            </Link>{" "}
            and press Resend on each queued message.
          </p>
        )}
        {!offline && health.queued > 0 && (
          <p role="status" className="rounded-md border bg-warning-soft p-3 text-sm text-on-warning-soft">
            {health.queued} {health.queued === 1 ? "message is" : "messages are"} waiting to be sent. Open{" "}
            <Link to="/channels" className="font-medium underline">
              Channels
            </Link>{" "}
            and press Resend.
          </p>
        )}

        <Button
          variant="outline"
          className="w-fit"
          onClick={() => {
            detail.reload();
            void health.refresh();
          }}
        >
          <RefreshCw />
          Check Now
        </Button>
      </CardContent>
    </Card>
  );
}
