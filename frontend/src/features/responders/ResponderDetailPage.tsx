import { lazy, Suspense, useState, type ReactNode } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { ArrowLeft, Check, Pencil, Power, QrCode, Trash2 } from "lucide-react";
import { useAuth } from "@/auth/context";
import { ConfirmDialog } from "@/components/ConfirmDialog";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useApi } from "@/hooks/use-api";
import { useList } from "@/hooks/use-list";
import { api, ApiClientError } from "@/lib/api";
import { formatDateTime, timeAgo } from "@/lib/format";
import { OnboardingQrDialog } from "@/features/responders/OnboardingQrDialog";
import { ResponderBadges } from "@/features/responders/ResponderBadges";
import { ResponderFormDialog } from "@/features/responders/ResponderFormDialog";
import type { ResponderFull, ResponderLocationItem } from "@/types/api";

const TrailMap = lazy(() => import("@/features/responders/TrailMap"));

function Field({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="flex flex-col gap-0.5">
      <dt className="text-xs text-muted-foreground">{label}</dt>
      <dd>{children}</dd>
    </div>
  );
}

export default function ResponderDetailPage() {
  const { id = "" } = useParams();
  const { user } = useAuth();
  const isAdmin = user?.role === "admin";
  const navigate = useNavigate();

  const detail = useApi<ResponderFull>(`/responders/${id}`);
  const trail = useList<ResponderLocationItem>(`/responders/${id}/locations`, { limit: 50, sort: "-recorded_at" });

  const [editOpen, setEditOpen] = useState(false);
  const [qrOpen, setQrOpen] = useState(false);
  const [deactivateOpen, setDeactivateOpen] = useState(false);
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);

  const r = detail.data;

  async function patch(body: Record<string, unknown>) {
    setActionError(null);
    try {
      await api.patch(`/responders/${id}`, body);
      detail.reload();
    } catch (err) {
      setActionError(err instanceof ApiClientError ? err.message : "Could not update the responder.");
    }
  }

  if (detail.loading && !r) {
    return (
      <div className="flex flex-col gap-4" aria-busy="true">
        <Skeleton className="h-9 w-64" />
        <Skeleton className="h-48" />
      </div>
    );
  }

  if (detail.error || !r) {
    const notFound = detail.error?.status === 404;
    return (
      <Card role="alert">
        <CardHeader>
          <CardTitle>{notFound ? "Responder Not Found" : "Could Not Load Responder"}</CardTitle>
          <CardDescription>{notFound ? "They may have been removed." : detail.error?.message}</CardDescription>
        </CardHeader>
        <CardContent className="flex gap-2">
          {!notFound && <Button onClick={detail.reload}>Retry</Button>}
          <Button variant="outline" render={<Link to="/responders" />}>
            Back to Responders
          </Button>
        </CardContent>
      </Card>
    );
  }

  const fixes = trail.data?.data ?? [];

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-col gap-2">
        <Button variant="ghost" size="sm" className="-ml-2 w-fit" render={<Link to="/responders" />}>
          <ArrowLeft />
          Responders
        </Button>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-3">
            <h1 className="tabular text-2xl font-bold tracking-tight">{r.call_sign}</h1>
            <ResponderBadges r={r} />
          </div>
          {isAdmin && (
            <div className="flex flex-wrap gap-2">
              {!r.is_registered && (
                <Button onClick={() => patch({ is_registered: true })}>
                  <Check />
                  Approve
                </Button>
              )}
              <Button variant="outline" onClick={() => setQrOpen(true)}>
                <QrCode />
                Onboarding QR
              </Button>
              <Button variant="outline" onClick={() => setEditOpen(true)}>
                <Pencil />
                Edit
              </Button>
              {r.is_active ? (
                <Button variant="outline" onClick={() => setDeactivateOpen(true)}>
                  <Power />
                  Deactivate
                </Button>
              ) : (
                <Button variant="outline" onClick={() => patch({ is_active: true })}>
                  <Power />
                  Reactivate
                </Button>
              )}
              <Button variant="outline" onClick={() => setDeleteOpen(true)}>
                <Trash2 className="text-destructive" />
                Delete
              </Button>
            </div>
          )}
        </div>
        <div aria-live="polite">{actionError && <p className="text-xs text-destructive">{actionError}</p>}</div>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>Profile</CardTitle>
        </CardHeader>
        <CardContent>
          <dl className="grid gap-x-6 gap-y-3 sm:grid-cols-2 lg:grid-cols-3">
            <Field label="Display name">{r.display_name ?? "—"}</Field>
            <Field label="Team">{r.team_type}</Field>
            <Field label="Assigned barangay">{r.assigned_barangay_name ?? "—"}</Field>
            <Field label="Last seen">
              <span className="tabular">{r.last_seen_at ? `${timeAgo(r.last_seen_at)} · ${formatDateTime(r.last_seen_at)}` : "Never"}</span>
            </Field>
            <Field label="Current barangay">{r.latest_location?.barangay_name ?? "—"}</Field>
            <Field label="Latest position">
              {r.latest_location ? (
                <span className="tabular">
                  {r.latest_location.lat.toFixed(5)}, {r.latest_location.lng.toFixed(5)}
                </span>
              ) : (
                "No beacon received"
              )}
            </Field>
            <Field label="Created">
              <span className="tabular">{formatDateTime(r.created_at)}</span>
            </Field>
          </dl>
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Beacon Trail</CardTitle>
          <CardDescription>Last {fixes.length} GPS fixes received over radio.</CardDescription>
        </CardHeader>
        <CardContent className="flex flex-col gap-4">
          {trail.error ? (
            <p role="alert" className="text-destructive">
              {trail.error.message}
            </p>
          ) : fixes.length === 0 ? (
            <p className="text-muted-foreground">{trail.loading ? "Loading…" : "No beacons received yet."}</p>
          ) : (
            <>
              <Suspense fallback={<Skeleton className="h-72" />}>
                <TrailMap points={fixes} />
              </Suspense>
              <Table>
                <TableHeader>
                  <TableRow>
                    <TableHead>Recorded</TableHead>
                    <TableHead>Position</TableHead>
                    <TableHead className="hidden sm:table-cell">Barangay</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {fixes.slice(0, 15).map((f) => (
                    <TableRow key={f.id}>
                      <TableCell className="tabular">{formatDateTime(f.recorded_at)}</TableCell>
                      <TableCell className="tabular">
                        {f.lat.toFixed(5)}, {f.lng.toFixed(5)}
                      </TableCell>
                      <TableCell className="hidden sm:table-cell">{f.barangay_name ?? "—"}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </>
          )}
        </CardContent>
      </Card>

      <ResponderFormDialog
        open={editOpen}
        onOpenChange={setEditOpen}
        responder={r}
        onSaved={() => detail.reload()}
      />
      <OnboardingQrDialog responder={qrOpen ? r : null} onClose={() => setQrOpen(false)} />
      <ConfirmDialog
        open={deactivateOpen}
        onOpenChange={setDeactivateOpen}
        title={`Deactivate ${r.call_sign}?`}
        description="The unit disappears from the nearest-responder and dispatch lists. Their radio packets are still recorded. You can reactivate them at any time."
        confirmLabel="Deactivate"
        onConfirm={async () => {
          await api.patch(`/responders/${id}`, { is_active: false });
          detail.reload();
        }}
      />
      <ConfirmDialog
        open={deleteOpen}
        onOpenChange={setDeleteOpen}
        title={`Delete ${r.call_sign}?`}
        description="Permanently removes this responder. If they are linked to incidents or messages the server may refuse; deactivate them instead to keep the history."
        confirmLabel="Delete"
        destructive
        onConfirm={async () => {
          await api.del(`/responders/${id}`);
          navigate("/responders", { replace: true });
        }}
      />
    </div>
  );
}
