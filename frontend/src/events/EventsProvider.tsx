import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { useLocation } from "react-router-dom";
import { EventsContext, type RfEventType, type RfHandler } from "@/events/context";
import { openEventStream, type StreamStatus } from "@/lib/sse";

type AnyHandler = (data: never) => void;

/**
 * Keeps ONE live connection to `/rf/events` for the whole signed-in session and fans each event
 * out to whichever screens subscribed (channels thread, sidebar badge, ...).
 */
export function EventsProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<StreamStatus>("connecting");
  const [unread, setUnread] = useState(0);
  const handlers = useRef(new Map<string, Set<AnyHandler>>());

  // The count only grows while you're elsewhere; opening Channels clears it.
  const onChannels = useLocation().pathname === "/channels";
  const onChannelsRef = useRef(onChannels);
  useEffect(() => {
    onChannelsRef.current = onChannels;
    if (onChannels) setUnread(0);
  }, [onChannels]);

  useEffect(
    () =>
      openEventStream(
        ({ event, data }) => {
          if ((event === "incident_received" || event === "message_received") && !onChannelsRef.current) {
            setUnread((n) => n + 1);
          }
          handlers.current.get(event)?.forEach((h) => (h as (d: unknown) => void)(data));
        },
        setStatus,
      ),
    [],
  );

  const subscribe = useCallback(<T extends RfEventType>(type: T, handler: RfHandler<T>) => {
    const set = handlers.current.get(type) ?? new Set<AnyHandler>();
    set.add(handler as AnyHandler);
    handlers.current.set(type, set);
    return () => void set.delete(handler as AnyHandler);
  }, []);

  const value = useMemo(() => ({ status, unread, subscribe }), [status, unread, subscribe]);
  return <EventsContext.Provider value={value}>{children}</EventsContext.Provider>;
}
