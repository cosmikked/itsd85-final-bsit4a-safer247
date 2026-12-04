import { lazy, Suspense, useEffect, useMemo, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { ChevronDown, SlidersHorizontal } from "lucide-react";
import { Alert, AlertDescription } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from "@/components/ui/collapsible";
import { Skeleton } from "@/components/ui/skeleton";
import { useApi } from "@/hooks/use-api";
import { useList } from "@/hooks/use-list";
import { useMediaQuery } from "@/hooks/use-media-query";
import { useUrlParams } from "@/hooks/use-url-params";
import { MapFilters } from "@/features/map/MapFilters";
import { MapSummary } from "@/features/map/MapSummary";
import { MAP_DEFAULTS, MAP_KEYS, matchesType, parseList, parseStatuses, trimTrail } from "@/features/map/filterModel";
import { INCIDENT_CAP, useMapData } from "@/features/map/useMapData";
import type { MapFocus, MapResponder } from "@/features/map/MapView";
import type { AppSettings, BarangayGeo, IncidentType } from "@/types/api";

const MapView = lazy(() => import("@/features/map/MapView"));
const FALLBACK_CENTER: [number, number] = [7.9186, 125.3286]; // San Fernando, Bukidnon

export default function MapPage() {
  const { values, update, clear } = useUrlParams(MAP_KEYS, MAP_DEFAULTS);
  const isDesktop = useMediaQuery("(min-width: 1024px)");
  const [panelOpen, setPanelOpen] = useState(false);

  const statuses = parseStatuses(values.status);
  const types = parseList(values.type, ",");
  const teams = parseList(values.team, "|");
  const incidentsOn = values.inc !== "0";
  const respondersOn = values.res !== "0";
  const trailsOn = values.trails !== "0";

  const data = useMapData({
    statuses,
    date: values.date,
    showInactive: values.inactive === "1",
    enableIncidents: incidentsOn,
    enableResponders: respondersOn,
  });

  const typeList = useList<IncidentType>("/incident-types", { limit: 100 });
  const barangays = useApi<{ data: BarangayGeo[] }>("/barangays?limit=100&include_geometry=true");
  const settings = useApi<AppSettings>("/settings");
  const center: [number, number] = settings.data
    ? [settings.data.hq_latitude, settings.data.hq_longitude]
    : FALLBACK_CENTER;

  // Type is filtered in the browser (the API takes one type at a time); status/date are server-side.
  const typed = useMemo(() => data.incidents.filter((i) => matchesType(i, types)), [data.incidents, values.type]); // eslint-disable-line react-hooks/exhaustive-deps
  const located = useMemo(() => typed.filter((i) => i.lat !== null && i.lng !== null), [typed]);
  const noLocation = typed.length - located.length;

  const teamOptions = useMemo(
    () => [...new Set(data.responders.map((r) => r.team_type))].sort((a, b) => a.localeCompare(b)),
    [data.responders],
  );
  const shownResponders = useMemo<MapResponder[]>(
    () =>
      data.responders
        .filter((r) => teams.length === 0 || teams.includes(r.team_type))
        .map((r) => ({ ...r, trailInWindow: trailsOn ? trimTrail(r, values.window) : [] })),
    [data.responders, values.team, trailsOn, values.window], // eslint-disable-line react-hooks/exhaustive-deps
  );
  const noPosition = shownResponders.filter((r) => !r.latest_location).length;

  // Re-fit when browser-side filters change (server-side ones are handled by `data.fitToken`).
  const [extraFit, setExtraFit] = useState(0);
  const clientKey = `${values.type}#${values.team}`;
  const firstClientKey = useRef(clientKey);
  useEffect(() => {
    if (firstClientKey.current === clientKey) return;
    firstClientKey.current = clientKey;
    setExtraFit((n) => n + 1);
  }, [clientKey]);
  const fitSignal = `${data.fitToken}-${extraFit}`;

  const [focus, setFocus] = useState<MapFocus | null>(null);
  const focusOn = (f: Omit<MapFocus, "nonce">) => {
    setFocus({ ...f, nonce: Date.now() });
    if (!isDesktop) setPanelOpen(false);
  };

  const truncated = incidentsOn && data.incidentTotal > INCIDENT_CAP;

  const panel = (
    <div className="flex flex-col gap-5">
      <MapFilters
        values={values}
        types={typeList.data?.data ?? []}
        teams={teamOptions}
        onChange={(patch) => update(patch)}
        onReset={() => clear(MAP_KEYS)}
        onFit={() => setExtraFit((n) => n + 1)}
        onRefresh={data.refresh}
        loading={data.loading}
        refreshedAt={data.refreshedAt}
      />
      <MapSummary
        incidents={located}
        responders={shownResponders.filter((r) => r.latest_location)}
        showIncidents={incidentsOn}
        showResponders={respondersOn}
        onFocus={focusOn}
      />
    </div>
  );

  return (
    <div className="flex flex-col gap-4">
      <h1 className="text-2xl font-bold tracking-tight">Live Map</h1>

      <div className="grid gap-4 lg:grid-cols-[19rem_minmax(0,1fr)]">
        {isDesktop ? (
          <Card className="h-fit p-4">{panel}</Card>
        ) : (
          <Collapsible open={panelOpen} onOpenChange={setPanelOpen}>
            <CollapsibleTrigger className="flex w-full items-center justify-between rounded-lg border bg-card px-4 py-3 text-sm font-medium">
              <span className="flex items-center gap-2">
                <SlidersHorizontal aria-hidden className="size-4" />
                Filters
              </span>
              <ChevronDown aria-hidden className={`size-4 transition-transform ${panelOpen ? "rotate-180" : ""}`} />
            </CollapsibleTrigger>
            <CollapsibleContent>
              <Card className="mt-2 p-4">{panel}</Card>
            </CollapsibleContent>
          </Collapsible>
        )}

        <div className="flex min-w-0 flex-col gap-3">
          {data.incidentsError && (
            <Alert variant="destructive">
              <AlertDescription className="flex flex-wrap items-center justify-between gap-2">
                Could not load incidents: {data.incidentsError.message}
                <Button size="sm" variant="outline" onClick={data.refresh}>
                  Retry
                </Button>
              </AlertDescription>
            </Alert>
          )}
          {data.respondersError && (
            <Alert variant="destructive">
              <AlertDescription className="flex flex-wrap items-center justify-between gap-2">
                Could not load responder positions: {data.respondersError.message}
                <Button size="sm" variant="outline" onClick={data.refresh}>
                  Retry
                </Button>
              </AlertDescription>
            </Alert>
          )}
          {truncated && (
            <Alert>
              <AlertDescription>
                Showing the first <span className="tabular">{INCIDENT_CAP}</span> of{" "}
                <span className="tabular">{data.incidentTotal}</span> matching incidents. Narrow the status or date filters.
              </AlertDescription>
            </Alert>
          )}
          {incidentsOn && noLocation > 0 && (
            <Alert>
              <AlertDescription>
                <span className="tabular">{noLocation}</span> matching incident{noLocation === 1 ? " has" : "s have"} no location and
                can’t be drawn.{" "}
                <Link to="/incidents" className="font-medium text-primary underline">
                  Open the incident list
                </Link>
                .
              </AlertDescription>
            </Alert>
          )}
          {respondersOn && noPosition > 0 && (
            <Alert>
              <AlertDescription>
                <span className="tabular">{noPosition}</span> unit{noPosition === 1 ? " hasn’t" : "s haven’t"} sent a beacon yet, so
                {noPosition === 1 ? " it isn’t" : " they aren’t"} on the map.
              </AlertDescription>
            </Alert>
          )}

          <div className="h-[60svh] min-h-[22rem] lg:h-[calc(100svh-12rem)]" aria-label="Map of incidents and responders">
            <Suspense fallback={<Skeleton className="h-full w-full" />}>
              <MapView
                center={center}
                barangays={barangays.data?.data ?? []}
                incidents={incidentsOn ? located : []}
                responders={respondersOn ? shownResponders : []}
                fitSignal={fitSignal}
                focus={focus}
              />
            </Suspense>
          </div>
        </div>
      </div>
    </div>
  );
}
