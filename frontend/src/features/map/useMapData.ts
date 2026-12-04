import { useCallback, useEffect, useRef, useState } from "react";
import { api, ApiClientError } from "@/lib/api";
import { buildQuery } from "@/lib/query";
import type { IncidentReport, IncidentStatus, ListEnvelope, TrackedResponder } from "@/types/api";
import { dateFromIso } from "@/features/map/filterModel";

export const INCIDENT_CAP = 500;
const PAGE = 100;
const TRAIL_POINTS = 50;

interface Options {
  statuses: IncidentStatus[];
  date: string;
  showInactive: boolean;
  enableIncidents: boolean;
  enableResponders: boolean;
}

const toError = (e: unknown) => (e instanceof ApiClientError ? e : new ApiClientError(0, "NETWORK", "Cannot reach the server."));

/**
 * Loads incidents (one paginated query per selected status, capped) and responder tracking.
 * Manual refresh only. `fitToken` bumps after a load caused by changed filters, never after a
 * plain Refresh, so refreshing keeps the dispatcher's current zoom and position.
 */
export function useMapData({ statuses, date, showInactive, enableIncidents, enableResponders }: Options) {
  const [tick, setTick] = useState(0);
  const [fitToken, setFitToken] = useState(0);
  const [refreshedAt, setRefreshedAt] = useState<number | null>(null);

  const [incidents, setIncidents] = useState<IncidentReport[]>([]);
  const [incidentTotal, setIncidentTotal] = useState(0);
  const [incidentsLoading, setIncidentsLoading] = useState(false);
  const [incidentsError, setIncidentsError] = useState<ApiClientError | null>(null);

  const [responders, setResponders] = useState<TrackedResponder[]>([]);
  const [respondersLoading, setRespondersLoading] = useState(false);
  const [respondersError, setRespondersError] = useState<ApiClientError | null>(null);

  const incKey = `${enableIncidents}|${statuses.join(",")}|${date}`;
  const resKey = `${enableResponders}|${showInactive}`;
  const lastIncKey = useRef<string | null>(null);
  const lastResKey = useRef<string | null>(null);

  useEffect(() => {
    const isRefresh = lastIncKey.current === incKey;
    lastIncKey.current = incKey;
    if (!enableIncidents || statuses.length === 0) {
      setIncidents([]);
      setIncidentTotal(0);
      setIncidentsError(null);
      if (!isRefresh) setFitToken((t) => t + 1);
      return;
    }
    let cancelled = false;
    setIncidentsLoading(true);
    (async () => {
      const rows: IncidentReport[] = [];
      let total = 0;
      for (const status of statuses) {
        for (let page = 1; rows.length < INCIDENT_CAP; page++) {
          const res = await api.get<ListEnvelope<IncidentReport>>(
            `/incident-reports${buildQuery({ status, date_from: dateFromIso(date), page, limit: PAGE, sort: "-reported_at" })}`,
          );
          if (page === 1) total += res.meta.total;
          rows.push(...res.data);
          if (page >= res.meta.total_pages) break;
        }
      }
      return { rows: rows.slice(0, INCIDENT_CAP), total };
    })()
      .then(({ rows, total }) => {
        if (cancelled) return;
        setIncidents(rows);
        setIncidentTotal(total);
        setIncidentsError(null);
        setRefreshedAt(Date.now());
        if (!isRefresh) setFitToken((t) => t + 1);
      })
      .catch((e: unknown) => !cancelled && setIncidentsError(toError(e)))
      .finally(() => !cancelled && setIncidentsLoading(false));
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps -- incKey captures the inputs
  }, [incKey, tick]);

  useEffect(() => {
    const isRefresh = lastResKey.current === resKey;
    lastResKey.current = resKey;
    if (!enableResponders) {
      setResponders([]);
      setRespondersError(null);
      if (!isRefresh) setFitToken((t) => t + 1);
      return;
    }
    let cancelled = false;
    setRespondersLoading(true);
    api
      .get<{ data: TrackedResponder[] }>(
        `/responders/tracking${buildQuery({ active_only: !showInactive, trail_limit: TRAIL_POINTS })}`,
      )
      .then((res) => {
        if (cancelled) return;
        setResponders(res.data);
        setRespondersError(null);
        setRefreshedAt(Date.now());
        if (!isRefresh) setFitToken((t) => t + 1);
      })
      .catch((e: unknown) => !cancelled && setRespondersError(toError(e)))
      .finally(() => !cancelled && setRespondersLoading(false));
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps -- resKey captures the inputs
  }, [resKey, tick]);

  const refresh = useCallback(() => setTick((t) => t + 1), []);

  return {
    incidents,
    incidentTotal,
    incidentsLoading,
    incidentsError,
    responders,
    respondersLoading,
    respondersError,
    loading: incidentsLoading || respondersLoading,
    refreshedAt,
    fitToken,
    refresh,
  };
}
