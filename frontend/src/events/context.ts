import { createContext, useContext, useEffect, useRef } from "react";
import type { StreamStatus } from "@/lib/sse";

/** Event names the backend publishes on `/rf/events`. */
export type RfEventType = "incident_received" | "message_received" | "beacon_received" | "message_tx";

export interface IncidentReceivedEvent {
  kind: "incident_report";
  incident_id: string;
  report_code: string;
  message_id: string;
  responder_id: string;
  call_sign: string;
  incident_type_name: string;
  is_unlisted_type: boolean;
  is_unregistered: boolean;
  lat: number | null;
  lng: number | null;
  barangay_name: string | null;
}

export interface MessageReceivedEvent {
  kind: "quick_message";
  message_id: string;
  responder_id: string;
  call_sign: string;
  body: string;
  is_unregistered: boolean;
  ack_incident_id: string | null;
  lat: number | null;
  lng: number | null;
  barangay_name: string | null;
}

export interface MessageTxEvent {
  message_id: string;
  transmission_status: string;
  body: string;
}

export interface RfEventMap {
  incident_received: IncidentReceivedEvent;
  message_received: MessageReceivedEvent;
  message_tx: MessageTxEvent;
  beacon_received: { kind: "beacon"; message_id: string; responder_id: string; call_sign: string };
}

export type RfHandler<T extends RfEventType> = (data: RfEventMap[T]) => void;

export interface EventsContextValue {
  status: StreamStatus;
  /** New incident reports and messages that arrived while you were away from /channels. */
  unread: number;
  subscribe: <T extends RfEventType>(type: T, handler: RfHandler<T>) => () => void;
}

export const EventsContext = createContext<EventsContextValue | null>(null);

export function useEvents(): EventsContextValue {
  const ctx = useContext(EventsContext);
  if (!ctx) throw new Error("useEvents must be used inside <EventsProvider>");
  return ctx;
}

/** Run `handler` whenever the backend publishes `type`. The latest handler is always used. */
export function useRfEvent<T extends RfEventType>(type: T, handler: RfHandler<T>): void {
  const { subscribe } = useEvents();
  const latest = useRef(handler);
  useEffect(() => {
    latest.current = handler;
  });
  useEffect(() => subscribe(type, (data) => latest.current(data)), [subscribe, type]);
}
