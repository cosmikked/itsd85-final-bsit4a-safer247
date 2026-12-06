import { useCallback, useEffect, useRef, useState } from "react";
import { useEvents, useRfEvent } from "@/events/context";
import {
  HIDDEN_KINDS,
  incidentItem,
  isHiddenKind,
  matchesQuery,
  mergeItems,
  messageItems,
  type FeedFilter,
  type FeedItem,
} from "@/features/channels/feed";
import { api } from "@/lib/api";
import { buildQuery } from "@/lib/query";
import type { IncidentReport, ListEnvelope, Message } from "@/types/api";

const PAGE = 50;

type Source = "messages" | "incidents";
interface Page {
  items: FeedItem[];
  count: number;
  /** Timestamp of the oldest row returned; the next "load older" asks for rows up to it. */
  oldest: string | null;
}

async function fetchPage(source: Source, q: string, before: string | null): Promise<Page> {
  if (source === "messages") {
    const res = await api.get<ListEnvelope<Message>>(
      `/messages${buildQuery({ limit: PAGE, sort: "-created_at", q, exclude_kind: HIDDEN_KINDS, date_to: before })}`,
    );
    return { items: res.data.flatMap(messageItems), count: res.data.length, oldest: res.data.at(-1)?.created_at ?? null };
  }
  const res = await api.get<ListEnvelope<IncidentReport>>(
    `/incident-reports${buildQuery({ limit: PAGE, sort: "-reported_at", q, date_to: before })}`,
  );
  return { items: res.data.map(incidentItem), count: res.data.length, oldest: res.data.at(-1)?.reported_at ?? null };
}

function sourcesFor(filter: FeedFilter): Source[] {
  return filter === "incidents" ? ["incidents"] : filter === "messages" ? ["messages"] : ["messages", "incidents"];
}

/**
 * The channel's rows: latest messages and incident reports merged by time (oldest first),
 * kept up to date by live events, with "load older" paging.
 */
export function useChannelFeed(filter: FeedFilter, q: string) {
  const { status } = useEvents();
  const [items, setItems] = useState<FeedItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<{ message: string } | null>(null);
  const [loadingOlder, setLoadingOlder] = useState(false);
  const [hasOlder, setHasOlder] = useState(false);
  const [nonce, setNonce] = useState(0);

  // Per-source paging state; refs because they never drive rendering on their own.
  const cursors = useRef<Record<Source, string | null>>({ messages: null, incidents: null });
  const more = useRef<Record<Source, boolean>>({ messages: false, incidents: false });
  const requestId = useRef(0);
  const live = useRef({ filter, q });
  const itemsRef = useRef<FeedItem[]>([]);
  useEffect(() => {
    live.current = { filter, q };
    itemsRef.current = items;
  });

  // Initial load, and again whenever the filter or search changes.
  useEffect(() => {
    const id = ++requestId.current;
    const sources = sourcesFor(filter);
    setLoading(true);
    setError(null);
    setItems([]);
    setHasOlder(false);
    Promise.all(sources.map((s) => fetchPage(s, q, null)))
      .then((pages) => {
        if (id !== requestId.current) return;
        cursors.current = { messages: null, incidents: null };
        more.current = { messages: false, incidents: false };
        sources.forEach((s, i) => {
          const page = pages[i];
          if (!page) return;
          cursors.current[s] = page.oldest;
          more.current[s] = page.count === PAGE;
        });
        setItems(mergeItems([], pages.flatMap((p) => p.items)));
        setHasOlder(sources.some((s) => more.current[s]));
        setLoading(false);
      })
      .catch((e: unknown) => {
        if (id !== requestId.current) return;
        setError({ message: e instanceof Error ? e.message : "Could not load the channel." });
        setLoading(false);
      });
  }, [filter, q, nonce]);

  const loadOlder = useCallback(async () => {
    const sources = sourcesFor(live.current.filter).filter((s) => more.current[s]);
    if (sources.length === 0) return;
    const id = requestId.current;
    setLoadingOlder(true);
    try {
      const pages = await Promise.all(sources.map((s) => fetchPage(s, live.current.q, cursors.current[s])));
      if (id !== requestId.current) return;
      const incoming = pages.flatMap((p) => p.items);
      const known = new Set(itemsRef.current.map((i) => i.key));
      const added = incoming.filter((i) => !known.has(i.key)).length;
      setItems((prev) => mergeItems(prev, incoming));
      sources.forEach((s, i) => {
        const page = pages[i];
        if (!page) return;
        cursors.current[s] = page.oldest ?? cursors.current[s];
        more.current[s] = page.count === PAGE;
      });
      // The cursor is inclusive. A full page of rows we already have means we can't go further back.
      if (added === 0) sources.forEach((s) => (more.current[s] = false));
      setHasOlder(sourcesFor(live.current.filter).some((s) => more.current[s]));
    } catch (e) {
      setError({ message: e instanceof Error ? e.message : "Could not load older messages." });
    } finally {
      setLoadingOlder(false);
    }
  }, []);

  const upsertMessage = useCallback((message: Message) => {
    const { filter: f, q: query } = live.current;
    if (f === "incidents" || isHiddenKind(message)) return;
    const rows = messageItems(message).filter((item) => matchesQuery(item, query));
    if (rows.length === 0) return;
    setItems((prev) => mergeItems(prev, rows));
  }, []);

  const upsertIncident = useCallback((incident: IncidentReport) => {
    const { filter: f, q: query } = live.current;
    if (f === "messages") return;
    const item = incidentItem(incident);
    if (!matchesQuery(item, query)) return;
    setItems((prev) => mergeItems(prev, [item]));
  }, []);

  const fetchMessage = useCallback(
    (id: string) => {
      api.get<Message>(`/messages/${id}`).then(upsertMessage, () => undefined);
    },
    [upsertMessage],
  );

  // Live events carry only ids and a few fields, so fetch the full row and merge it in.
  useRfEvent("message_received", (e) => fetchMessage(e.message_id));
  useRfEvent("message_tx", (e) => fetchMessage(e.message_id));
  useRfEvent("incident_received", (e) => {
    api.get<IncidentReport>(`/incident-reports/${e.incident_id}`).then(upsertIncident, () => undefined);
  });

  // After the stream drops and comes back we may have missed events: merge in the latest rows.
  const seen = useRef({ open: false, down: false });
  useEffect(() => {
    if (status === "open") {
      if (seen.current.down) {
        const { filter: f, q: query } = live.current;
        Promise.all(sourcesFor(f).map((s) => fetchPage(s, query, null)))
          .then((pages) => setItems((prev) => mergeItems(prev, pages.flatMap((p) => p.items))))
          .catch(() => undefined);
      }
      seen.current = { open: true, down: false };
    } else if (seen.current.open) {
      seen.current.down = true;
    }
  }, [status]);

  const retry = useCallback(() => setNonce((n) => n + 1), []);

  return { items, loading, error, loadingOlder, hasOlder, loadOlder, upsertMessage, retry };
}
