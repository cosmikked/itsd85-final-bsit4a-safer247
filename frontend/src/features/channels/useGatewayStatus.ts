import { useCallback, useEffect, useState } from "react";
import { useRfEvent } from "@/events/context";
import { api } from "@/lib/api";
import type { ListEnvelope, Message, RfGatewayStatus } from "@/types/api";

const POLL_MS = 15_000;

/**
 * RF Gateway health (public `/api/health`) and how many outgoing messages are waiting in the queue.
 * Refreshed every 15 s, and right after any transmission.
 */
export function useGatewayStatus() {
  const [status, setStatus] = useState<RfGatewayStatus | "unknown">("unknown");
  const [queued, setQueued] = useState(0);

  const refresh = useCallback(async () => {
    try {
      const res = await fetch("/api/health");
      const body = (await res.json()) as { rf_gateway?: string };
      setStatus(body.rf_gateway === "connected" || body.rf_gateway === "degraded" ? body.rf_gateway : "offline");
    } catch {
      setStatus("unknown");
    }
    try {
      const q = await api.get<ListEnvelope<Message>>(
        "/messages?direction=outgoing&transmission_status=queued&limit=1",
      );
      setQueued(q.meta.total);
    } catch {
      /* keep the last known count */
    }
  }, []);

  useEffect(() => {
    void refresh();
    const t = window.setInterval(() => void refresh(), POLL_MS);
    return () => window.clearInterval(t);
  }, [refresh]);

  useRfEvent("message_tx", () => void refresh());

  return { status, queued, refresh };
}
