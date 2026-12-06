import { useCallback, useState } from "react";
import { api, ApiClientError } from "@/lib/api";
import { playWavBase64 } from "@/lib/tx-audio";
import type { MessageDetail, MessageTxResponse } from "@/types/api";

export interface TxNotice {
  tone: "success" | "warning" | "error";
  text: string;
  /** Base64 WAV the browser refused to autoplay; shown as a "Play Radio Audio" button. */
  replay?: string;
}

export interface SendPayload {
  body: string;
  use_gps: boolean;
  lat?: number;
  lng?: number;
}

/**
 * Send or resend a broadcast, then play the returned AFSK audio through the speakers.
 * `busy` stays true until playback ends so two transmissions never overlap (half-duplex).
 */
export function useTransmit(onSaved: (message: MessageDetail) => void) {
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<TxNotice | null>(null);

  const handle = useCallback(
    async (res: MessageTxResponse) => {
      onSaved(res.message);
      const status = res.message.transmission_status;
      if (res.rf_gateway_offline || status === "queued") {
        setNotice({
          tone: "warning",
          text: "RF Gateway is offline, so the message was saved as queued. Use Resend once the gateway is back.",
        });
        return;
      }
      if (status === "failed" || !res.audio_wav_base64) {
        setNotice({ tone: "error", text: "The message was saved but no radio audio was produced. Try Resend." });
        return;
      }
      setNotice({ tone: "success", text: "Transmitting over radio…" });
      const ok = await playWavBase64(res.audio_wav_base64);
      setNotice(
        ok
          ? { tone: "success", text: "Message transmitted." }
          : {
              tone: "warning",
              text: "The browser blocked automatic audio. Play it manually so the radio can transmit.",
              replay: res.audio_wav_base64,
            },
      );
    },
    [onSaved],
  );

  const run = useCallback(
    async (call: () => Promise<MessageTxResponse>): Promise<boolean> => {
      setBusy(true);
      setNotice(null);
      try {
        await handle(await call());
        return true;
      } catch (err) {
        setNotice({
          tone: "error",
          text: err instanceof ApiClientError ? err.message : "Could not reach the server. Try again.",
        });
        return false;
      } finally {
        setBusy(false);
      }
    },
    [handle],
  );

  const send = useCallback(
    (payload: SendPayload) => run(() => api.post<MessageTxResponse>("/messages", payload)),
    [run],
  );
  const resend = useCallback(
    (id: string) => run(() => api.post<MessageTxResponse>(`/messages/${id}/resend`)),
    [run],
  );

  const replay = useCallback(async (base64: string) => {
    setBusy(true);
    const ok = await playWavBase64(base64);
    setBusy(false);
    setNotice(ok ? { tone: "success", text: "Message transmitted." } : { tone: "error", text: "Audio could not be played." });
  }, []);

  return { busy, notice, dismiss: () => setNotice(null), send, resend, replay };
}
