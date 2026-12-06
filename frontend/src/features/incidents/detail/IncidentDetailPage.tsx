import { lazy, Suspense, type ReactNode } from "react";
import { Link, useParams } from "react-router-dom";
import { ArrowLeft, Pencil, RadioTower } from "lucide-react";
import { useAuth } from "@/auth/context";
import { IncidentTypeLabel } from "@/components/IncidentTypeLabel";
import { StatusBadge } from "@/components/StatusBadge";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { useRfEvent } from "@/events/context";
import { useApi } from "@/hooks/use-api";
import { useList } from "@/hooks/use-list";
import { formatDateTime } from "@/lib/format";
import { CloseControls } from "@/features/incidents/detail/CloseControls";
import { DispatchPanel } from "@/features/incidents/detail/DispatchPanel";
import { NotesTimeline } from "@/features/incidents/detail/NotesTimeline";
import { UnlistedTypeAlert } from "@/features/incidents/detail/UnlistedTypeAlert";
import type { IncidentDetail, IncidentType, NearestRespondersResponse, Responder } from "@/types/api";

const IncidentMiniMap = lazy(() => import("@/features/incidents/detail/IncidentMiniMap"));

function Field({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="flex flex-col gap-0.5">
      <dt className="text-xs text-muted-foreground">{label}</dt>
      <dd>{children}</dd>
    </div>
  );
}

export default function IncidentDetailPage() {
  const { id = "" } = useParams();
  const { user } = useAuth();
  const isAdmin = user?.role === "admin";

  const detail = useApi<IncidentDetail>(`/incident-reports/${id}`);
  const incident = detail.data;
  const closed = incident?.status === "resolved" || incident?.status === "dismissed";
  const open = incident !== null && !closed;

  // Only needed while the incident can still be dispatched.
  const nearest = useApi<NearestRespondersResponse>(open ? `/incident-reports/${id}/nearest-responders?limit=5` : null);
  const responders = useList<Responder>("/responders", { is_active: true, limit: 100 });
  const types = useList<IncidentType>("/incident-types", { limit: 100 });

  function refresh() {
    detail.reload();
    nearest.reload();
  }

  // A responder's "en route" ACK is filed by the backend as a note on this incident. Reload when one
  // for this incident arrives so the timeline updates without a manual refresh. The backend publishes
  // the event after it commits the note, so the reload always includes it.
  useRfEvent("message_received", (event) => {
    if (event.ack_incident_id === id) detail.reload();
  });

  if (detail.loading && !incident) {
    return (
      <div className="flex flex-col gap-4" aria-busy="true">
        <Skeleton className="h-9 w-64" />
        <Skeleton className="h-64" />
        <Skeleton className="h-48" />
      </div>
    );
  }

  if (detail.error || !incident) {
    const notFound = detail.error?.status === 404;
    return (
      <Card role="alert">
        <CardHeader>
          <CardTitle>{notFound ? "Incident Not Found" : "Could Not Load Incident"}</CardTitle>
          <CardDescription>{notFound ? "It may have been deleted." : detail.error?.message}</CardDescription>
        </CardHeader>
        <CardContent className="flex gap-2">
          {!notFound && <Button onClick={detail.reload}>Retry</Button>}
          <Button variant="outline" render={<Link to="/incidents" />}>
            Back to Incidents
          </Button>
        </CardContent>
      </Card>
    );
  }

  const hasPoint = incident.lat !== null && incident.lng !== null;
  const isRf = incident.source === "rf_aprs";

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-col gap-2">
        <Button variant="ghost" size="sm" className="-ml-2 w-fit" render={<Link to="/incidents" />}>
          <ArrowLeft />
          Incidents
        </Button>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-3">
            <h1 className="tabular text-2xl font-bold tracking-tight">{incident.report_code}</h1>
            <StatusBadge status={incident.status} />
            <IncidentTypeLabel incident={incident} />
          </div>
          <Button variant="outline" size="sm" render={<Link to={`/incidents/${incident.id}/edit`} />}>
            <Pencil />
            Edit
          </Button>
        </div>
      </div>

      {isRf && (
        <Alert>
          <RadioTower />
          <AlertTitle>Unverified radio report</AlertTitle>
          <AlertDescription>
            Received over open APRS radio with no authentication. Confirm with the reporter or another source before
            committing resources.
          </AlertDescription>
        </Alert>
      )}
      {incident.reporter_is_registered === false && (
        <Alert className="border-warning/40 bg-warning-soft text-on-warning-soft">
          <AlertTitle>Unregistered call sign: {incident.reporter_call_sign}</AlertTitle>
          <AlertDescription className="text-on-warning-soft">
            This unit isn’t on the roster yet.
            {isAdmin && incident.responder_id && (
              <>
                {" "}
                <Link to={`/responders/${incident.responder_id}`} className="font-medium underline">
                  Review and approve
                </Link>
                .
              </>
            )}
          </AlertDescription>
        </Alert>
      )}
      {incident.is_unlisted_type && (
        <UnlistedTypeAlert
          incident={incident}
          types={types.data?.data ?? []}
          isAdmin={isAdmin}
          onChanged={refresh}
        />
      )}

      <div className="grid gap-4 lg:grid-cols-3">
        {/* Action column first in the DOM so dispatch is reachable early on phones. */}
        <div className="flex flex-col gap-4 lg:col-start-3 lg:row-start-1">
          <DispatchPanel
            incident={incident}
            nearest={nearest.data}
            nearestLoading={nearest.loading}
            activeResponders={responders.data?.data ?? []}
            onDispatched={refresh}
          />
          <CloseControls incident={incident} onChanged={refresh} />
        </div>

        <div className="flex min-w-0 flex-col gap-4 lg:col-span-2 lg:col-start-1 lg:row-start-1">
          <Card>
            <CardHeader>
              <CardTitle>Report Details</CardTitle>
            </CardHeader>
            <CardContent className="flex flex-col gap-4">
              <p className="whitespace-pre-wrap">{incident.details}</p>
              <dl className="grid gap-x-6 gap-y-3 sm:grid-cols-2">
                <Field label="Barangay">{incident.barangay_name ?? "—"}</Field>
                <Field label="Location">{incident.location_description ?? "—"}</Field>
                <Field label="Coordinates">
                  {hasPoint ? (
                    <span className="tabular">
                      {incident.lat?.toFixed(5)}, {incident.lng?.toFixed(5)}
                    </span>
                  ) : (
                    "No GPS fix"
                  )}
                </Field>
                <Field label="Source">{isRf ? "Radio (APRS)" : "Manual (HQ)"}</Field>
                <Field label="Reporter">
                  <span className="tabular">{incident.reporter_call_sign ?? "HQ (manual)"}</span>
                  {incident.reporter_is_registered === false && (
                    <Badge variant="outline" className="ml-1.5 border-transparent bg-warning-soft text-on-warning-soft">
                      Unregistered
                    </Badge>
                  )}
                </Field>
                <Field label="Assigned">
                  <span className="tabular">{incident.assigned_responder_call_sign ?? "—"}</span>
                </Field>
                <Field label="Reported">
                  <span className="tabular">{formatDateTime(incident.reported_at)}</span>
                </Field>
                <Field label="Dispatched">
                  <span className="tabular">{incident.dispatched_at ? formatDateTime(incident.dispatched_at) : "—"}</span>
                </Field>
              </dl>
            </CardContent>
          </Card>

          {hasPoint && incident.lat !== null && incident.lng !== null && (
            <Card>
              <CardHeader>
                <CardTitle>Location</CardTitle>
                <CardDescription>Red: incident. Green: nearest active responders.</CardDescription>
              </CardHeader>
              <CardContent>
                <Suspense fallback={<Skeleton className="h-64" />}>
                  <IncidentMiniMap
                    lat={incident.lat}
                    lng={incident.lng}
                    responders={nearest.data?.data ?? []}
                    selectedId={incident.assigned_responder_id}
                  />
                </Suspense>
              </CardContent>
            </Card>
          )}

          <NotesTimeline incidentId={incident.id} notes={incident.notes} onAdded={detail.reload} />
        </div>
      </div>
    </div>
  );
}
