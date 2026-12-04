import { useState } from "react";
import { CheckCircle2, XCircle } from "lucide-react";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { api, ApiClientError } from "@/lib/api";
import { formatDateTime } from "@/lib/format";
import type { IncidentDetail } from "@/types/api";

type Action = "resolved" | "dismissed";

const COPY: Record<Action, { title: string; body: string; confirm: string; note: string }> = {
  resolved: {
    title: "Resolve this incident?",
    body: "Marks the response as complete. The notes timeline is kept.",
    confirm: "Resolve",
    note: "Marked resolved.",
  },
  dismissed: {
    title: "Dismiss this incident?",
    body: "Closes it as a false alarm or duplicate. The notes timeline is kept.",
    confirm: "Dismiss",
    note: "Dismissed (false alarm / no action needed).",
  },
};

export function CloseControls({ incident, onChanged }: { incident: IncidentDetail; onChanged: () => void }) {
  const [action, setAction] = useState<Action | null>(null);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const closedAt = incident.resolved_at ?? incident.dismissed_at;
  const isClosed = incident.status === "resolved" || incident.status === "dismissed";
  // open → dispatched → resolved; dismiss is allowed from open or dispatched (FLOWS.md status machine).
  const canResolve = incident.status === "dispatched";
  const canDismiss = incident.status === "open" || incident.status === "dispatched";

  async function confirm() {
    if (!action) return;
    setPending(true);
    setError(null);
    try {
      await api.patch(`/incident-reports/${incident.id}`, { status: action });
      // Leave a timeline entry of who closed it; the status change itself is already saved.
      await api.post(`/incident-reports/${incident.id}/notes`, { note: COPY[action].note }).catch(() => undefined);
      setAction(null);
      onChanged();
    } catch (err) {
      setError(err instanceof ApiClientError ? err.message : "Could not update the incident.");
    } finally {
      setPending(false);
    }
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Close Incident</CardTitle>
        <CardDescription>
          {isClosed
            ? `${incident.status === "resolved" ? "Resolved" : "Dismissed"} ${closedAt ? formatDateTime(closedAt) : ""}`
            : "Resolve when the response is complete, or dismiss a false alarm."}
        </CardDescription>
      </CardHeader>
      {!isClosed && (
        <CardContent className="flex flex-col gap-2">
          <Button disabled={!canResolve} onClick={() => setAction("resolved")}>
            <CheckCircle2 />
            Resolve
          </Button>
          {!canResolve && <p className="text-xs text-muted-foreground">Dispatch a responder before resolving.</p>}
          <Button variant="outline" disabled={!canDismiss} onClick={() => setAction("dismissed")}>
            <XCircle />
            Dismiss
          </Button>
          <div aria-live="polite">{error && <p className="text-xs text-destructive">{error}</p>}</div>
        </CardContent>
      )}

      <AlertDialog open={action !== null} onOpenChange={(o) => !o && !pending && setAction(null)}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>{action ? COPY[action].title : ""}</AlertDialogTitle>
            <AlertDialogDescription>{action ? COPY[action].body : ""}</AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel disabled={pending}>Cancel</AlertDialogCancel>
            <AlertDialogAction disabled={pending} onClick={confirm}>
              {pending ? "Saving…" : action ? COPY[action].confirm : ""}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </Card>
  );
}
