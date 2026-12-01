# SAFER 247 (ITSD 85 Edition) — Engineering & Defense Testing TODO

## RF Gateway (`rf-gateway/`)

- [ ] **Test concurrent `POST /decode-audio` streaming requests (`_stream_lock` serialization):**
  - **Why:** If two HTTP audio-ingest requests arrive at the same instant (e.g., two browser tabs open or overlapping mic chunks), interleaving their 20 ms UDP `:7355` audio slices into Direwolf would mix the two waveforms into garbage.
  - **What to verify:** Send two simultaneous `mode=stream` requests containing two different valid APRS WAV/PCM payloads (e.g., `bcn_gps.wav` and `qm_gps.wav`) in parallel threads against the running `rf-gateway` container and confirm `_stream_lock` serializes them cleanly so **both** packets decode accurately with zero garbled/dropped frames (great live-defense proof if the panel asks about concurrent audio ingestion!).
