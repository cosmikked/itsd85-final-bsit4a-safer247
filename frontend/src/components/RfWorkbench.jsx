import { useCallback, useEffect, useRef, useState } from "react";
import {
  ApiClientError,
  clearSession,
  getRfStatus,
  ingestAudio,
  loadSession,
  login,
  saveSession,
  sendQuickMessage,
  subscribeRfEvents,
} from "../lib/api";
import {
  TX_AUTO_MUTE_TAIL_MS,
  base64ToUint8Array,
  createMicBridge,
  playWavBase64,
} from "../lib/audio";

const MAX_BODY_LENGTH = 175;
const MAX_FEED_ITEMS = 50;
const MAX_PENDING_MIC_CHUNKS = 4;

const EVENT_BADGE_STYLES = {
  message_tx: "bg-blue-100 text-blue-800 border-blue-200",
  message_rx: "bg-emerald-100 text-emerald-800 border-emerald-200",
  beacon: "bg-sky-100 text-sky-800 border-sky-200",
  incident: "bg-red-100 text-red-800 border-red-200",
  incident_note: "bg-amber-100 text-amber-800 border-amber-200",
};

function formatTime(isoString) {
  try {
    return new Date(isoString).toLocaleTimeString([], {
      hour: "2-digit",
      minute: "2-digit",
      second: "2-digit",
    });
  } catch {
    return isoString;
  }
}

export default function RfWorkbench() {
  // --- Auth state ---
  const [session, setSession] = useState(() => loadSession());
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [authError, setAuthError] = useState("");
  const [authLoading, setAuthLoading] = useState(false);

  // --- RF Gateway & SSE status ---
  const [rfStatus, setRfStatus] = useState(null);
  const [rfStatusLoading, setRfStatusLoading] = useState(false);
  const [sseStatus, setSseStatus] = useState("disconnected");
  const [sseEvents, setSseEvents] = useState([]);

  // --- TX composer state ---
  const [messageBody, setMessageBody] = useState("TEST SAFER 247 AUDIO CHECK");
  const [useGps, setUseGps] = useState(true);
  const [txSending, setTxSending] = useState(false);
  const [txPlaying, setTxPlaying] = useState(false);
  const [txMuted, setTxMuted] = useState(false);
  const [txError, setTxError] = useState("");
  const [lastTx, setLastTx] = useState(null);

  // --- RX Mic Bridge & WAV loopback state ---
  const [micActive, setMicActive] = useState(false);
  const [micSampleRate, setMicSampleRate] = useState(null);
  const [micLevel, setMicLevel] = useState(0);
  const [micError, setMicError] = useState("");
  const [micStats, setMicStats] = useState({ chunksSent: 0, lastError: "" });
  const [loopbackMode, setLoopbackMode] = useState("stream");
  const [loopbackLoading, setLoopbackLoading] = useState(false);
  const [loopbackError, setLoopbackError] = useState("");
  const [lastIngest, setLastIngest] = useState(null);

  // Refs for Web Audio lifecycle & serialized chunk uploads.
  const micBridgeRef = useRef(null);
  const txMuteTimerRef = useRef(null);
  const txMutedRef = useRef(false);
  const pcmQueueRef = useRef([]);
  const pcmUploadingRef = useRef(false);
  const tokenRef = useRef(session?.access_token ?? null);

  useEffect(() => {
    tokenRef.current = session?.access_token ?? null;
  }, [session]);

  const stopMicBridge = useCallback(async () => {
    pcmQueueRef.current = [];
    if (micBridgeRef.current) {
      await micBridgeRef.current.stop();
      micBridgeRef.current = null;
    }
    setMicActive(false);
    setMicSampleRate(null);
    setMicLevel(0);
  }, []);

  const handleLogout = useCallback(
    async (reason = "") => {
      await stopMicBridge();
      if (txMuteTimerRef.current !== null) {
        window.clearTimeout(txMuteTimerRef.current);
        txMuteTimerRef.current = null;
      }
      clearSession();
      setSession(null);
      setRfStatus(null);
      setSseStatus("disconnected");
      setAuthError(reason);
    },
    [stopMicBridge],
  );

  // Clean up mic and timers if component unmounts.
  useEffect(() => {
    return () => {
      if (txMuteTimerRef.current !== null) {
        window.clearTimeout(txMuteTimerRef.current);
      }
      if (micBridgeRef.current) {
        micBridgeRef.current.stop();
      }
    };
  }, []);

  const refreshRfStatus = useCallback(async () => {
    const token = tokenRef.current;
    if (!token) return;
    setRfStatusLoading(true);
    try {
      const data = await getRfStatus(token);
      setRfStatus(data);
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 401) {
        await handleLogout("Session expired. Please sign in again.");
      } else {
        setRfStatus({
          status: "offline",
          direwolf_running: false,
          kiss_status: "disconnected",
          rf_gateway_url: "unreachable",
        });
      }
    } finally {
      setRfStatusLoading(false);
    }
  }, [handleLogout]);

  // Poll RF gateway status and open authenticated SSE stream once signed in.
  useEffect(() => {
    if (!session?.access_token) return undefined;

    refreshRfStatus();
    const statusPollId = window.setInterval(refreshRfStatus, 10000);

    const unsubscribe = subscribeRfEvents(session.access_token, {
      onStatusChange: (nextStatus) => setSseStatus(nextStatus),
      onAuthExpired: () => {
        handleLogout("Session expired. Please sign in again.");
      },
      onEvent: (evt) => {
        setSseEvents((prev) => [evt, ...prev].slice(0, MAX_FEED_ITEMS));
      },
    });

    return () => {
      window.clearInterval(statusPollId);
      unsubscribe();
    };
  }, [session?.access_token, refreshRfStatus, handleLogout]);

  // Strict PRD auto-mute helper: mute mic immediately during TX playback + 500 ms tail.
  const engageTxAutoMute = useCallback(() => {
    if (txMuteTimerRef.current !== null) {
      window.clearTimeout(txMuteTimerRef.current);
      txMuteTimerRef.current = null;
    }
    txMutedRef.current = true;
    setTxMuted(true);
    setTxPlaying(true);
    pcmQueueRef.current = [];
    micBridgeRef.current?.setMuted(true);
  }, []);

  const releaseTxAutoMuteWithTail = useCallback(() => {
    setTxPlaying(false);
    if (txMuteTimerRef.current !== null) {
      window.clearTimeout(txMuteTimerRef.current);
    }
    txMuteTimerRef.current = window.setTimeout(() => {
      txMuteTimerRef.current = null;
      txMutedRef.current = false;
      setTxMuted(false);
      micBridgeRef.current?.setMuted(false);
    }, TX_AUTO_MUTE_TAIL_MS);
  }, []);

  const playTxAudio = useCallback(
    async (base64Wav) => {
      if (!base64Wav) return;
      await playWavBase64(base64Wav, {
        onStart: engageTxAutoMute,
        onEnd: releaseTxAutoMuteWithTail,
      });
    },
    [engageTxAutoMute, releaseTxAutoMuteWithTail],
  );

  // Drain queued 500 ms PCM16 chunks one-at-a-time so Direwolf UDP receives audio in order.
  const drainPcmQueue = useCallback(async () => {
    if (pcmUploadingRef.current) return;
    pcmUploadingRef.current = true;

    try {
      while (pcmQueueRef.current.length > 0) {
        const token = tokenRef.current;
        if (!token || txMutedRef.current) {
          pcmQueueRef.current = [];
          break;
        }

        const chunkBuffer = pcmQueueRef.current.shift();
        try {
          const result = await ingestAudio(token, chunkBuffer, {
            mode: "stream",
            contentType: "application/octet-stream",
            flushSilenceMs: 0,
          });
          setMicStats((prev) => ({ chunksSent: prev.chunksSent + 1, lastError: "" }));
          if (result.decoded_frames > 0 || result.events?.length > 0) {
            setLastIngest({ ...result, source: "live_mic", at: new Date().toISOString() });
          }
        } catch (err) {
          if (err instanceof ApiClientError && err.status === 401) {
            await handleLogout("Session expired. Please sign in again.");
            break;
          }
          setMicStats((prev) => ({
            chunksSent: prev.chunksSent,
            lastError: err?.message || "Audio ingest failed.",
          }));
        }
      }
    } finally {
      pcmUploadingRef.current = false;
    }
  }, [handleLogout]);

  const handleToggleMic = async () => {
    setMicError("");
    if (micActive) {
      await stopMicBridge();
      return;
    }

    try {
      const bridge = await createMicBridge({
        onLevel: (rms) => setMicLevel(rms),
        onPcmChunk: (pcmBuffer) => {
          if (txMutedRef.current) return;
          if (pcmQueueRef.current.length >= MAX_PENDING_MIC_CHUNKS) {
            // Drop oldest chunk if backend/gateway is backed up.
            pcmQueueRef.current.shift();
          }
          pcmQueueRef.current.push(pcmBuffer);
          drainPcmQueue();
        },
      });
      bridge.setMuted(txMutedRef.current);
      micBridgeRef.current = bridge;
      setMicSampleRate(bridge.actualSampleRate);
      setMicActive(true);
    } catch (err) {
      setMicError(err?.message || "Unable to access microphone.");
    }
  };

  const handleLoginSubmit = async (event) => {
    event.preventDefault();
    setAuthError("");
    setAuthLoading(true);
    try {
      const data = await login(username.trim(), password);
      saveSession(data);
      setSession(data);
      setPassword("");
    } catch (err) {
      setAuthError(err?.message || "Login failed. Check that FastAPI is running on port 8000.");
    } finally {
      setAuthLoading(false);
    }
  };

  const handleSendMessage = async (event) => {
    event.preventDefault();
    if (!session?.access_token) return;

    const trimmed = messageBody.trim();
    if (!trimmed) {
      setTxError("Message body cannot be empty.");
      return;
    }

    setTxError("");
    setTxSending(true);
    try {
      const result = await sendQuickMessage(session.access_token, {
        body: trimmed,
        useGps,
      });
      setLastTx(result);
      refreshRfStatus();

      if (result.audio_wav_base64) {
        try {
          await playTxAudio(result.audio_wav_base64);
        } catch (audioErr) {
          setTxError(
            `Message encoded, but browser audio playback failed: ${audioErr?.message || "Blocked"}`,
          );
        }
      }
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 401) {
        await handleLogout("Session expired. Please sign in again.");
      } else {
        setTxError(err?.message || "Failed to transmit message.");
      }
    } finally {
      setTxSending(false);
    }
  };

  const handleReplayLastTx = async () => {
    if (!lastTx?.audio_wav_base64) return;
    setTxError("");
    try {
      await playTxAudio(lastTx.audio_wav_base64);
    } catch (err) {
      setTxError(err?.message || "Unable to replay audio.");
    }
  };

  const runWavIngest = async (wavBytes, sourceLabel) => {
    if (!session?.access_token) return;
    setLoopbackError("");
    setLoopbackLoading(true);
    try {
      const result = await ingestAudio(session.access_token, wavBytes, {
        mode: loopbackMode,
        contentType: "audio/wav",
        flushSilenceMs: loopbackMode === "stream" ? 250 : 0,
      });
      setLastIngest({ ...result, source: sourceLabel, at: new Date().toISOString() });
    } catch (err) {
      if (err instanceof ApiClientError && err.status === 401) {
        await handleLogout("Session expired. Please sign in again.");
      } else {
        setLoopbackError(err?.message || "WAV decode failed.");
      }
    } finally {
      setLoopbackLoading(false);
    }
  };

  const handleLoopbackLastTx = async () => {
    if (!lastTx?.audio_wav_base64) return;
    const wavBytes = base64ToUint8Array(lastTx.audio_wav_base64);
    await runWavIngest(wavBytes, "tx_wav_loopback");
  };

  const handleWavFileUpload = async (event) => {
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) return;
    const bytes = new Uint8Array(await file.arrayBuffer());
    await runWavIngest(bytes, `file:${file.name}`);
  };

  const gatewayHealthy = rfStatus?.status === "ok" && rfStatus?.direwolf_running;
  const micBadgeLabel = !micActive ? "MIC OFF" : txMuted ? "MIC MUTED (TX)" : "MIC LISTENING";
  const micBadgeStyle = !micActive
    ? "bg-slate-700 text-slate-200"
    : txMuted
      ? "bg-amber-500 text-slate-950"
      : "bg-emerald-500 text-slate-950";

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900">
      {/* Top Operational Header Bar */}
      <header className="bg-slate-900 text-white shadow-sm">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-3 px-4 py-3">
          <div>
            <p className="text-xs font-semibold tracking-wider text-sky-300 uppercase">
              LDRRMO San Fernando, Bukidnon
            </p>
            <h1 className="text-base font-bold sm:text-lg">
              SAFER 247 — RF Audio TX/RX Workbench
            </h1>
          </div>

          {session && (
            <div className="flex flex-wrap items-center gap-2 text-xs font-semibold">
              <span
                className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 ${
                  gatewayHealthy
                    ? "bg-emerald-500/20 text-emerald-200 ring-1 ring-emerald-400/40"
                    : "bg-red-500/20 text-red-200 ring-1 ring-red-400/40"
                }`}
              >
                <span
                  className={`h-2 w-2 rounded-full ${
                    gatewayHealthy ? "bg-emerald-400" : "bg-red-400"
                  }`}
                />
                RF Gateway: {rfStatus ? `${rfStatus.status} / KISS ${rfStatus.kiss_status}` : "..."}
              </span>

              <span className={`inline-flex items-center rounded-full px-2.5 py-1 ${micBadgeStyle}`}>
                {micBadgeLabel}
              </span>

              <button
                type="button"
                onClick={refreshRfStatus}
                disabled={rfStatusLoading}
                className="rounded-md border border-slate-600 px-2.5 py-1 text-slate-200 hover:bg-slate-800 disabled:opacity-50"
              >
                {rfStatusLoading ? "Checking..." : "Refresh"}
              </button>

              <span className="hidden text-slate-300 sm:inline">
                {session.user.username} ({session.user.role})
              </span>

              <button
                type="button"
                onClick={() => handleLogout("")}
                className="rounded-md bg-slate-700 px-2.5 py-1 text-white hover:bg-slate-600"
              >
                Log out
              </button>
            </div>
          )}
        </div>
      </header>

      <main className="mx-auto max-w-6xl px-4 py-6">
        {!session ? (
          /* Compact Login Form (zero hard-coded credentials) */
          <section className="mx-auto max-w-md rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
            <h2 className="text-lg font-bold text-slate-900">Sign in to Command Center</h2>
            <p className="mt-1 text-sm text-slate-600">
              Authenticate with your seeded admin or dispatcher account to test RF audio TX/RX.
            </p>

            <form onSubmit={handleLoginSubmit} className="mt-5 space-y-4">
              <div>
                <label htmlFor="login-username" className="block text-sm font-medium text-slate-700">
                  Username
                </label>
                <input
                  id="login-username"
                  type="text"
                  autoComplete="username"
                  required
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  className="mt-1 block w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-blue-600 focus:ring-2 focus:ring-blue-600/20 focus:outline-none"
                  placeholder="admin"
                />
              </div>

              <div>
                <label htmlFor="login-password" className="block text-sm font-medium text-slate-700">
                  Password
                </label>
                <input
                  id="login-password"
                  type="password"
                  autoComplete="current-password"
                  required
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  className="mt-1 block w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 focus:border-blue-600 focus:ring-2 focus:ring-blue-600/20 focus:outline-none"
                />
              </div>

              {authError && (
                <div
                  role="alert"
                  className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-800"
                >
                  {authError}
                </div>
              )}

              <button
                type="submit"
                disabled={authLoading}
                className="w-full rounded-lg bg-slate-900 px-4 py-2.5 text-sm font-semibold text-white hover:bg-slate-800 disabled:opacity-50"
              >
                {authLoading ? "Signing in..." : "Sign In"}
              </button>
            </form>
          </section>
        ) : (
          <div className="space-y-6">
            {/* Offline Gateway Warning Banner (T3) */}
            {rfStatus && !gatewayHealthy && (
              <div
                role="alert"
                className="rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-900"
              >
                <strong>RF Gateway Offline / Degraded:</strong> Direwolf running:{" "}
                <code>{String(rfStatus.direwolf_running)}</code>, KISS:{" "}
                <code>{rfStatus.kiss_status}</code>. Outbound messages will safely persist as{" "}
                <code>queued</code> until <code>rf-gateway</code> is online.
              </div>
            )}

            <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
              {/* TX Card */}
              <section className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
                <div className="flex items-center justify-between gap-2">
                  <h2 className="text-base font-bold text-slate-900">
                    1. Transmit APRS Quick Message (TX)
                  </h2>
                  <span className="rounded bg-slate-100 px-2 py-0.5 font-mono text-xs text-slate-700">
                    [QM|S247]
                  </span>
                </div>
                <p className="mt-1 text-xs text-slate-600">
                  Browser → FastAPI <code>POST /api/v1/messages</code> → rf-gateway{" "}
                  <code>/encode-afsk</code> → 48 kHz Bell 202 AFSK WAV played on speakers.
                </p>

                <form onSubmit={handleSendMessage} className="mt-4 space-y-4">
                  <div>
                    <div className="flex items-center justify-between">
                      <label htmlFor="tx-body" className="text-sm font-medium text-slate-700">
                        Message Body
                      </label>
                      <span
                        className={`font-mono text-xs ${
                          messageBody.length > MAX_BODY_LENGTH
                            ? "font-bold text-red-700"
                            : "text-slate-500"
                        }`}
                      >
                        {messageBody.length} / {MAX_BODY_LENGTH}
                      </span>
                    </div>
                    <textarea
                      id="tx-body"
                      rows={3}
                      maxLength={MAX_BODY_LENGTH}
                      value={messageBody}
                      onChange={(e) => setMessageBody(e.target.value)}
                      className="mt-1 block w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 focus:border-blue-600 focus:ring-2 focus:ring-blue-600/20 focus:outline-none"
                      placeholder="Enter broadcast advisory or test message..."
                    />
                  </div>

                  <label className="flex items-center gap-2 text-sm text-slate-700">
                    <input
                      type="checkbox"
                      checked={useGps}
                      onChange={(e) => setUseGps(e.target.checked)}
                      className="h-4 w-4 rounded border-slate-300 text-blue-600"
                    />
                    Include HQ GPS coordinates (unchecked uses <code>:ALL</code> no-GPS mode)
                  </label>

                  {txError && (
                    <div
                      role="alert"
                      className="rounded-lg border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-800"
                    >
                      {txError}
                    </div>
                  )}

                  <div className="flex flex-wrap gap-2">
                    <button
                      type="submit"
                      disabled={txSending || txPlaying}
                      className="rounded-lg bg-blue-700 px-4 py-2 text-sm font-semibold text-white hover:bg-blue-800 disabled:opacity-50"
                    >
                      {txSending
                        ? "Modulating..."
                        : txPlaying
                          ? "Playing AFSK Audio..."
                          : "Send & Play AFSK Audio"}
                    </button>

                    <button
                      type="button"
                      onClick={handleReplayLastTx}
                      disabled={!lastTx?.audio_wav_base64 || txPlaying}
                      className="rounded-lg border border-slate-300 bg-white px-3.5 py-2 text-sm font-medium text-slate-800 hover:bg-slate-50 disabled:opacity-50"
                    >
                      Replay Last TX Audio
                    </button>
                  </div>
                </form>

                {lastTx && (
                  <div className="mt-5 space-y-2 rounded-lg border border-slate-200 bg-slate-50 p-3 text-xs">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span className="font-semibold text-slate-800">Last TX Result</span>
                      <span
                        className={`rounded-full px-2 py-0.5 font-semibold ${
                          lastTx.rf_gateway_offline
                            ? "bg-amber-100 text-amber-900"
                            : "bg-emerald-100 text-emerald-900"
                        }`}
                      >
                        {lastTx.message.transmission_status}
                      </span>
                    </div>
                    <div>
                      <span className="font-medium text-slate-600">Raw TNC-2:</span>
                      <pre className="mt-1 overflow-x-auto rounded bg-slate-900 p-2 font-mono text-[11px] text-emerald-300">
                        {lastTx.message.raw_tnc2 || "(none)"}
                      </pre>
                    </div>
                    <p className="text-slate-600">
                      WAV payload:{" "}
                      {lastTx.audio_wav_base64
                        ? `${Math.round((lastTx.audio_wav_base64.length * 3) / 4 / 1024)} KB (48 kHz mono PCM16)`
                        : "none (gateway offline)"}
                    </p>
                  </div>
                )}
              </section>

              {/* RX Card */}
              <section className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
                <div className="flex items-center justify-between gap-2">
                  <h2 className="text-base font-bold text-slate-900">
                    2. Receive &amp; Decode Audio (RX)
                  </h2>
                  <span className="rounded bg-slate-100 px-2 py-0.5 font-mono text-xs text-slate-700">
                    48 kHz PCM16
                  </span>
                </div>
                <p className="mt-1 text-xs text-slate-600">
                  Mic / WAV → FastAPI <code>POST /api/v1/rf/audio-ingest</code> → Direwolf →
                  PostGIS + SSE.
                </p>

                {/* Live Mic Bridge Controls */}
                <div className="mt-4 rounded-lg border border-slate-200 bg-slate-50 p-3.5">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div>
                      <h3 className="text-sm font-semibold text-slate-900">
                        Live Acoustic Mic Bridge
                      </h3>
                      <p className="text-xs text-slate-600">
                        EC/NS/AGC disabled · Strict auto-mute during TX + 500 ms tail
                      </p>
                    </div>
                    <button
                      type="button"
                      onClick={handleToggleMic}
                      className={`rounded-lg px-3.5 py-2 text-sm font-semibold text-white ${
                        micActive
                          ? "bg-red-700 hover:bg-red-800"
                          : "bg-emerald-700 hover:bg-emerald-800"
                      }`}
                    >
                      {micActive ? "Stop Mic Bridge" : "Start Mic Bridge"}
                    </button>
                  </div>

                  {/* Input Level Meter */}
                  <div className="mt-3">
                    <div className="flex items-center justify-between text-xs text-slate-600">
                      <span>
                        Input Level {micSampleRate ? `(HW ${micSampleRate} Hz → 48 kHz)` : ""}
                      </span>
                      <span className="font-mono">
                        Chunks sent: {micStats.chunksSent}
                      </span>
                    </div>
                    <div className="mt-1 h-2.5 w-full overflow-hidden rounded-full bg-slate-200">
                      <div
                        className={`h-full transition-all duration-75 ${
                          txMuted ? "bg-amber-500" : "bg-emerald-600"
                        }`}
                        style={{ width: `${Math.min(100, Math.round(micLevel * 220))}%` }}
                      />
                    </div>
                  </div>

                  {(micError || micStats.lastError) && (
                    <div
                      role="alert"
                      className="mt-2 rounded border border-red-200 bg-red-50 px-2.5 py-1.5 text-xs text-red-800"
                    >
                      {micError || micStats.lastError}
                    </div>
                  )}
                </div>

                {/* WAV Loopback & File Upload Tester */}
                <div className="mt-4 rounded-lg border border-slate-200 p-3.5">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <h3 className="text-sm font-semibold text-slate-900">
                      Loopback &amp; WAV Upload Tester
                    </h3>
                    <div className="flex items-center gap-2 text-xs">
                      <label htmlFor="rx-mode-select" className="font-medium text-slate-700">
                        Direwolf Mode:
                      </label>
                      <select
                        id="rx-mode-select"
                        value={loopbackMode}
                        onChange={(e) => setLoopbackMode(e.target.value)}
                        className="rounded border border-slate-300 bg-white px-2 py-1 text-xs text-slate-900"
                      >
                        <option value="stream">stream (Live UDP :7355 + KISS)</option>
                        <option value="wav">wav (atest CLI)</option>
                      </select>
                    </div>
                  </div>

                  <p className="mt-1 text-xs text-slate-600">
                    Note: Identical <code>[QM]</code> bodies arriving within 15 seconds are
                    intentionally suppressed by echo dedup (<code>deduped_echoes</code>). Change the
                    message text between repeat loopbacks.
                  </p>

                  <div className="mt-3 flex flex-wrap items-center gap-2">
                    <button
                      type="button"
                      onClick={handleLoopbackLastTx}
                      disabled={!lastTx?.audio_wav_base64 || loopbackLoading}
                      className="rounded-lg bg-slate-900 px-3.5 py-2 text-xs font-semibold text-white hover:bg-slate-800 disabled:opacity-50"
                    >
                      {loopbackLoading ? "Decoding..." : "Loopback Last TX WAV to Direwolf"}
                    </button>

                    <label className="cursor-pointer rounded-lg border border-slate-300 bg-white px-3.5 py-2 text-xs font-semibold text-slate-800 hover:bg-slate-50">
                      Upload .WAV File
                      <input
                        type="file"
                        accept=".wav,audio/wav"
                        onChange={handleWavFileUpload}
                        disabled={loopbackLoading}
                        className="sr-only"
                      />
                    </label>
                  </div>

                  {loopbackError && (
                    <div
                      role="alert"
                      className="mt-2 rounded border border-red-200 bg-red-50 px-2.5 py-1.5 text-xs text-red-800"
                    >
                      {loopbackError}
                    </div>
                  )}
                </div>

                {/* Last /audio-ingest Inspector */}
                {lastIngest && (
                  <div className="mt-4 rounded-lg border border-slate-200 bg-slate-50 p-3 text-xs">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span className="font-semibold text-slate-800">
                        Last Ingest ({lastIngest.source} · mode={lastIngest.mode})
                      </span>
                      <span className="font-mono text-slate-500">{formatTime(lastIngest.at)}</span>
                    </div>

                    <div className="mt-2 grid grid-cols-3 gap-2 text-center sm:grid-cols-6">
                      {[
                        ["Decoded", lastIngest.decoded_frames],
                        ["Messages", lastIngest.created_messages],
                        ["Beacons", lastIngest.created_beacons],
                        ["Incidents", lastIngest.created_incidents],
                        ["Echo Dedup", lastIngest.deduped_echoes],
                        ["Ignored", lastIngest.ignored_non_s247],
                      ].map(([label, value]) => (
                        <div key={label} className="rounded bg-white p-1.5 ring-1 ring-slate-200">
                          <div className="font-mono text-sm font-bold text-slate-900">{value}</div>
                          <div className="text-[10px] text-slate-600">{label}</div>
                        </div>
                      ))}
                    </div>

                    {lastIngest.events?.length > 0 && (
                      <pre className="mt-2 max-h-36 overflow-auto rounded bg-slate-900 p-2 font-mono text-[11px] text-sky-200">
                        {JSON.stringify(lastIngest.events, null, 2)}
                      </pre>
                    )}
                  </div>
                )}
              </section>
            </div>

            {/* Live SSE Event Feed */}
            <section className="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-2">
                  <h2 className="text-base font-bold text-slate-900">
                    3. Live RF Event Stream (SSE)
                  </h2>
                  <span
                    className={`rounded-full px-2.5 py-0.5 text-xs font-semibold ${
                      sseStatus === "connected"
                        ? "bg-emerald-100 text-emerald-800"
                        : sseStatus === "connecting" || sseStatus === "reconnecting"
                          ? "bg-amber-100 text-amber-800"
                          : "bg-slate-200 text-slate-700"
                    }`}
                  >
                    {sseStatus}
                  </span>
                </div>

                <button
                  type="button"
                  onClick={() => setSseEvents([])}
                  disabled={sseEvents.length === 0}
                  className="rounded-md border border-slate-300 px-2.5 py-1 text-xs font-medium text-slate-700 hover:bg-slate-50 disabled:opacity-50"
                >
                  Clear Feed
                </button>
              </div>

              <p className="mt-1 text-xs text-slate-600">
                Streaming authenticated <code>GET /api/v1/rf/events</code> in real time. Every
                decoded packet and outbound TX event appears here immediately.
              </p>

              {sseEvents.length === 0 ? (
                <div className="mt-4 rounded-lg border border-dashed border-slate-300 px-4 py-8 text-center text-sm text-slate-500">
                  No RF events yet. Send a Quick Message, click Loopback WAV, or transmit from your
                  Android phone while Mic Bridge is listening.
                </div>
              ) : (
                <ul className="mt-4 divide-y divide-slate-200 rounded-lg border border-slate-200">
                  {sseEvents.map((item) => {
                    const badgeClass =
                      EVENT_BADGE_STYLES[item.event] ||
                      "bg-slate-100 text-slate-800 border-slate-200";
                    const payload = item.data && typeof item.data === "object" ? item.data : null;

                    return (
                      <li key={item.id} className="p-3 text-xs">
                        <div className="flex flex-wrap items-center justify-between gap-2">
                          <div className="flex flex-wrap items-center gap-2">
                            <span
                              className={`rounded border px-2 py-0.5 font-mono text-[11px] font-semibold ${badgeClass}`}
                            >
                              {item.event}
                            </span>
                            {payload?.call_sign && (
                              <span className="font-mono font-bold text-slate-900">
                                {payload.call_sign}
                              </span>
                            )}
                            {payload?.is_unregistered && (
                              <span className="rounded bg-amber-100 px-1.5 py-0.5 font-semibold text-amber-900">
                                Unregistered
                              </span>
                            )}
                            {payload?.is_inactive && (
                              <span className="rounded bg-red-100 px-1.5 py-0.5 font-semibold text-red-900">
                                Inactive
                              </span>
                            )}
                            {payload?.is_unlisted_type && (
                              <span className="rounded bg-purple-100 px-1.5 py-0.5 font-semibold text-purple-900">
                                Unlisted Type
                              </span>
                            )}
                          </div>
                          <span className="font-mono text-slate-500">
                            {formatTime(item.receivedAt)}
                          </span>
                        </div>

                        {(payload?.body || payload?.details) && (
                          <p className="mt-1.5 text-sm text-slate-900">
                            {payload.body || payload.details}
                          </p>
                        )}

                        <pre className="mt-1.5 overflow-x-auto rounded bg-slate-50 p-2 font-mono text-[11px] text-slate-700">
                          {JSON.stringify(item.data)}
                        </pre>
                      </li>
                    );
                  })}
                </ul>
              )}
            </section>
          </div>
        )}
      </main>
    </div>
  );
}
