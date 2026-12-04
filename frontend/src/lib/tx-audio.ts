/**
 * Plays outgoing AFSK WAVs through the speakers (PRD: web → radio is acoustic).
 *
 * The Always-On Mic Bridge (increment 4.8) subscribes via `onTxPlayback` so it can mute the
 * microphone while this plays and for 500 ms after (half-duplex, avoids decoding our own TX).
 */
type Listener = (playing: boolean) => void;
const listeners = new Set<Listener>();

export function onTxPlayback(listener: Listener): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

const emit = (playing: boolean) => listeners.forEach((l) => l(playing));

/** Resolves true if the audio played to the end, false if the browser blocked/failed playback. */
export async function playWavBase64(base64: string): Promise<boolean> {
  const audio = new Audio(`data:audio/wav;base64,${base64}`);
  emit(true);
  try {
    await audio.play();
    await new Promise<void>((resolve) => {
      audio.onended = () => resolve();
      audio.onerror = () => resolve();
    });
    return true;
  } catch {
    return false;
  } finally {
    window.setTimeout(() => emit(false), 500);
  }
}
