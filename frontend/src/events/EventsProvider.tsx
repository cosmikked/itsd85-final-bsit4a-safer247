import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { EventsContext, type RfEventType, type RfHandler } from "@/events/context";
import { openEventStream, type StreamStatus } from "@/lib/sse";

type AnyHandler = (data: never) => void;

/**
 * Keeps ONE live connection to `/rf/events` for the whole signed-in session and fans each event
 * out to whichever screens subscribed (channels thread, sidebar badge, ...).
 */
export function EventsProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<StreamStatus>("connecting");
  const handlers = useRef(new Map<string, Set<AnyHandler>>());

  useEffect(
    () =>
      openEventStream(
        ({ event, data }) => {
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

  const value = useMemo(() => ({ status, subscribe }), [status, subscribe]);
  return <EventsContext.Provider value={value}>{children}</EventsContext.Provider>;
}
