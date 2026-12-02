/**
 * Browser Web Audio helpers for SAFER 247 Bell 202 AFSK TX playback and
 * Always-On 48 kHz mono PCM16 Acoustic Mic Bridge (T1, T2).
 */

export const TARGET_SAMPLE_RATE = 48000;
export const CHUNK_DURATION_MS = 500;
export const CHUNK_SAMPLES = (TARGET_SAMPLE_RATE * CHUNK_DURATION_MS) / 1000; // 24,000 samples = 48,000 bytes
export const TX_AUTO_MUTE_TAIL_MS = 500;

export function base64ToUint8Array(base64) {
  const binary = window.atob(base64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

export function base64ToWavBlob(base64) {
  return new Blob([base64ToUint8Array(base64)], { type: "audio/wav" });
}

/**
 * Play a base64-encoded 48 kHz AFSK WAV through the browser's speaker output.
 * Always calls `onStart` before playback and `onEnd` once playback ends or fails.
 */
export async function playWavBase64(base64, { onStart, onEnd } = {}) {
  const blob = base64ToWavBlob(base64);
  const url = URL.createObjectURL(blob);
  const audio = new Audio(url);
  audio.preload = "auto";

  let finished = false;
  const cleanup = () => {
    if (finished) return;
    finished = true;
    URL.revokeObjectURL(url);
    onEnd?.();
  };

  onStart?.();

  return new Promise((resolve, reject) => {
    audio.addEventListener(
      "ended",
      () => {
        cleanup();
        resolve();
      },
      { once: true },
    );

    audio.addEventListener(
      "error",
      () => {
        cleanup();
        reject(new Error("Browser failed to play the modulated AFSK WAV audio."));
      },
      { once: true },
    );

    audio.play().catch((err) => {
      cleanup();
      reject(err);
    });
  });
}

function resampleLinear(samples, inputRate, targetRate) {
  if (inputRate === targetRate || samples.length === 0) {
    return samples;
  }
  const ratio = inputRate / targetRate;
  const outputLength = Math.max(1, Math.round(samples.length / ratio));
  const out = new Float32Array(outputLength);

  for (let i = 0; i < outputLength; i += 1) {
    const srcIndex = i * ratio;
    const low = Math.floor(srcIndex);
    const high = Math.min(low + 1, samples.length - 1);
    const weight = srcIndex - low;
    out[i] = samples[low] * (1 - weight) + samples[high] * weight;
  }
  return out;
}

function float32ToPcm16Buffer(samples) {
  const buffer = new ArrayBuffer(samples.length * 2);
  const view = new DataView(buffer);
  for (let i = 0; i < samples.length; i += 1) {
    const clamped = Math.max(-1, Math.min(1, samples[i]));
    const int16 = clamped < 0 ? Math.round(clamped * 0x8000) : Math.round(clamped * 0x7fff);
    view.setInt16(i * 2, int16, true); // Little-endian signed 16-bit PCM
  }
  return buffer;
}

function computeRms(samples) {
  if (samples.length === 0) return 0;
  let sumSq = 0;
  for (let i = 0; i < samples.length; i += 1) {
    sumSq += samples[i] * samples[i];
  }
  return Math.min(1, Math.sqrt(sumSq / samples.length));
}

const WORKLET_PROCESSOR_SOURCE = `
class SaferPcmCaptureProcessor extends AudioWorkletProcessor {
  process(inputs) {
    const input = inputs[0];
    if (input && input[0] && input[0].length > 0) {
      // Copy mono channel samples before posting across the audio thread boundary.
      this.port.postMessage(new Float32Array(input[0]));
    }
    return true;
  }
}
registerProcessor("safer-pcm-capture", SaferPcmCaptureProcessor);
`;

/**
 * Start the live 48 kHz mono PCM16 Acoustic Mic Bridge with all voice DSP disabled
 * (`echoCancellation`, `noiseSuppression`, `autoGainControl` all set to `false`).
 */
export async function createMicBridge({ onPcmChunk, onLevel }) {
  if (!navigator.mediaDevices?.getUserMedia) {
    throw new Error("This browser does not support microphone capture (getUserMedia).");
  }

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

  const AudioCtx = window.AudioContext || window.webkitAudioContext;
  const audioContext = new AudioCtx({ sampleRate: TARGET_SAMPLE_RATE });
  if (audioContext.state === "suspended") {
    await audioContext.resume();
  }

  const actualSampleRate = audioContext.sampleRate;
  const sourceNode = audioContext.createMediaStreamSource(stream);

  // Silent gain node keeps the graph running without routing mic audio to speakers.
  const silentSink = audioContext.createGain();
  silentSink.gain.value = 0;

  let muted = false;
  let stopped = false;
  let pendingChunks = [];
  let pendingSamples = 0;

  const handleFloatSamples = (rawSamples) => {
    if (stopped) return;

    if (muted) {
      pendingChunks = [];
      pendingSamples = 0;
      onLevel?.(0);
      return;
    }

    onLevel?.(computeRms(rawSamples));
    const normalized = resampleLinear(rawSamples, actualSampleRate, TARGET_SAMPLE_RATE);
    pendingChunks.push(normalized);
    pendingSamples += normalized.length;

    while (pendingSamples >= CHUNK_SAMPLES) {
      const merged = new Float32Array(pendingSamples);
      let offset = 0;
      for (const piece of pendingChunks) {
        merged.set(piece, offset);
        offset += piece.length;
      }

      const emitSlice = merged.subarray(0, CHUNK_SAMPLES);
      const remainder = merged.subarray(CHUNK_SAMPLES);
      pendingChunks = remainder.length > 0 ? [new Float32Array(remainder)] : [];
      pendingSamples = remainder.length;

      onPcmChunk?.(float32ToPcm16Buffer(emitSlice));
    }
  };

  let processorNode = null;
  let workletUrl = null;

  if (audioContext.audioWorklet) {
    const workletBlob = new Blob([WORKLET_PROCESSOR_SOURCE], { type: "application/javascript" });
    workletUrl = URL.createObjectURL(workletBlob);
    await audioContext.audioWorklet.addModule(workletUrl);
    processorNode = new AudioWorkletNode(audioContext, "safer-pcm-capture", {
      numberOfInputs: 1,
      numberOfOutputs: 1,
      channelCount: 1,
    });
    processorNode.port.onmessage = (event) => {
      if (event.data instanceof Float32Array) {
        handleFloatSamples(event.data);
      }
    };
  } else {
    // Fallback for browsers without AudioWorklet support.
    processorNode = audioContext.createScriptProcessor(4096, 1, 1);
    processorNode.onaudioprocess = (event) => {
      const input = event.inputBuffer.getChannelData(0);
      handleFloatSamples(new Float32Array(input));
    };
  }

  sourceNode.connect(processorNode);
  processorNode.connect(silentSink);
  silentSink.connect(audioContext.destination);

  return {
    actualSampleRate,
    setMuted(nextMuted) {
      muted = Boolean(nextMuted);
      if (muted) {
        pendingChunks = [];
        pendingSamples = 0;
        onLevel?.(0);
      }
    },
    async stop() {
      if (stopped) return;
      stopped = true;
      pendingChunks = [];
      pendingSamples = 0;
      onLevel?.(0);

      try {
        sourceNode.disconnect();
        processorNode.disconnect();
        silentSink.disconnect();
      } catch {
        // Ignore already-disconnected node errors during teardown.
      }
      if (workletUrl) {
        URL.revokeObjectURL(workletUrl);
      }
      for (const track of stream.getTracks()) {
        track.stop();
      }
      if (audioContext.state !== "closed") {
        await audioContext.close();
      }
    },
  };
}
