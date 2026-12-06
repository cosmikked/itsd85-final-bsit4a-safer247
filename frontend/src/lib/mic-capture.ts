/**
 * Raw microphone capture for the Mic Bridge: 48 kHz mono PCM16 in 500 ms chunks with every voice
 * filter switched off. Echo cancellation, noise suppression and auto gain would smear the Bell 202
 * modem tones, so the browser does no processing at all (PRD T2); the backend and rf-gateway decode.
 */
export const TARGET_SAMPLE_RATE = 48_000;
export const CHUNK_SAMPLES = TARGET_SAMPLE_RATE / 2; // 500 ms = 24,000 samples = 48,000 bytes

/** Runs on the audio thread and hands each block of samples to the page. */
const WORKLET_SOURCE = `
class SaferPcmCapture extends AudioWorkletProcessor {
  process(inputs) {
    const channel = inputs[0] && inputs[0][0];
    if (channel && channel.length > 0) this.port.postMessage(new Float32Array(channel));
    return true;
  }
}
registerProcessor("safer-pcm-capture", SaferPcmCapture);
`;

export interface MicCapture {
  sampleRate: number;
  /** Drop audio while muted (used during our own transmission). */
  setMuted: (muted: boolean) => void;
  /** False until the browser lets the audio graph run (it needs a click first after a reload). */
  isRunning: () => boolean;
  resume: () => Promise<boolean>;
  stop: () => Promise<void>;
}

interface Handlers {
  onPcmChunk: (pcm16: ArrayBuffer) => void;
  /** Loudness of the latest block, 0..1 (RMS). */
  onLevel: (rms: number) => void;
}

function resampleLinear(samples: Float32Array, from: number, to: number): Float32Array {
  if (from === to || samples.length === 0) return samples;
  const ratio = from / to;
  const out = new Float32Array(Math.max(1, Math.round(samples.length / ratio)));
  for (let i = 0; i < out.length; i += 1) {
    const at = i * ratio;
    const low = Math.floor(at);
    const high = Math.min(low + 1, samples.length - 1);
    const w = at - low;
    out[i] = (samples[low] ?? 0) * (1 - w) + (samples[high] ?? 0) * w;
  }
  return out;
}

function toPcm16(samples: Float32Array): ArrayBuffer {
  const buffer = new ArrayBuffer(samples.length * 2);
  const view = new DataView(buffer);
  for (let i = 0; i < samples.length; i += 1) {
    const s = Math.max(-1, Math.min(1, samples[i] ?? 0));
    view.setInt16(i * 2, s < 0 ? Math.round(s * 0x8000) : Math.round(s * 0x7fff), true); // little-endian
  }
  return buffer;
}

function rms(samples: Float32Array): number {
  if (samples.length === 0) return 0;
  let sum = 0;
  for (const s of samples) sum += s * s;
  return Math.min(1, Math.sqrt(sum / samples.length));
}

export async function createMicCapture({ onPcmChunk, onLevel }: Handlers): Promise<MicCapture> {
  const stream = await navigator.mediaDevices.getUserMedia({
    audio: {
      channelCount: 1,
      sampleRate: { ideal: TARGET_SAMPLE_RATE },
      echoCancellation: false,
      noiseSuppression: false,
      autoGainControl: false,
    },
    video: false,
  });

  let audioContext: AudioContext | null = null;
  let workletUrl: string | null = null;
  try {
    try {
      audioContext = new AudioContext({ sampleRate: TARGET_SAMPLE_RATE });
    } catch {
      audioContext = new AudioContext(); // some browsers refuse a fixed rate; we resample below
    }
    if (!audioContext.audioWorklet) throw new Error("This browser cannot capture raw audio (no AudioWorklet).");

    const ctx = audioContext;
    workletUrl = URL.createObjectURL(new Blob([WORKLET_SOURCE], { type: "application/javascript" }));
    await ctx.audioWorklet.addModule(workletUrl);
    if (ctx.state === "suspended") await ctx.resume().catch(() => undefined);

    const source = ctx.createMediaStreamSource(stream);
    const node = new AudioWorkletNode(ctx, "safer-pcm-capture", { numberOfInputs: 1, numberOfOutputs: 1, channelCount: 1 });
    const silent = ctx.createGain(); // keeps the graph alive without playing the mic through the speakers
    silent.gain.value = 0;

    let muted = false;
    let stopped = false;
    let pieces: Float32Array[] = [];
    let pending = 0;
    const clear = () => {
      pieces = [];
      pending = 0;
    };

    node.port.onmessage = (event: MessageEvent<unknown>) => {
      if (stopped || !(event.data instanceof Float32Array)) return;
      if (muted) {
        clear();
        onLevel(0);
        return;
      }
      onLevel(rms(event.data));
      const normalized = resampleLinear(event.data, ctx.sampleRate, TARGET_SAMPLE_RATE);
      pieces.push(normalized);
      pending += normalized.length;
      while (pending >= CHUNK_SAMPLES) {
        const merged = new Float32Array(pending);
        let offset = 0;
        for (const p of pieces) {
          merged.set(p, offset);
          offset += p.length;
        }
        const rest = merged.slice(CHUNK_SAMPLES);
        pieces = rest.length ? [rest] : [];
        pending = rest.length;
        onPcmChunk(toPcm16(merged.subarray(0, CHUNK_SAMPLES)));
      }
    };

    source.connect(node);
    node.connect(silent);
    silent.connect(ctx.destination);

    return {
      sampleRate: ctx.sampleRate,
      setMuted(next) {
        muted = next;
        if (next) {
          clear();
          onLevel(0);
        }
      },
      isRunning: () => ctx.state === "running",
      resume: async () => {
        await ctx.resume().catch(() => undefined);
        return ctx.state === "running";
      },
      async stop() {
        if (stopped) return;
        stopped = true;
        clear();
        onLevel(0);
        try {
          source.disconnect();
          node.disconnect();
          silent.disconnect();
        } catch {
          /* already disconnected */
        }
        if (workletUrl) URL.revokeObjectURL(workletUrl);
        stream.getTracks().forEach((t) => t.stop());
        if (ctx.state !== "closed") await ctx.close();
      },
    };
  } catch (err) {
    // Setup failed after the mic was opened: release it so the browser's recording light goes off.
    stream.getTracks().forEach((t) => t.stop());
    if (workletUrl) URL.revokeObjectURL(workletUrl);
    if (audioContext && audioContext.state !== "closed") await audioContext.close().catch(() => undefined);
    throw err;
  }
}
