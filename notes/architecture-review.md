# SAFER 247: Architecture Review Notes

> **Written:** 2026-12-01 (during Phase 1 → Phase 2 transition)
> **Status:** 📝 *Under review. Nothing here has been changed in the code yet.*
> **How to use this file:** For each finding, read the plain-English explanation, then run the **"See it fail yourself"** steps. Only approve a fix once you've watched the failure happen and understand why. Tick the checkbox when you've decided.

---

## 0. Summary verdict

The overall architecture is **sound for the ITSD 85 constraints. Keep it.** No stack change is needed. The findings below are a handful of targeted fixes:

| ID | Severity | One-line summary | Can I reproduce it now? |
| --- | --- | --- | --- |
| H1 | 🔴 High | `rf-gateway` freezes (even `/health`) while decoding audio | ✅ Yes, no Docker needed |
| H2 | 🔴 High | Two browsers streaming mic audio → **neither** decodes | ✅ Yes, needs `rf-gateway` container |
| H3 | 🔴 High | Mic chunks arriving out of order → packet lost | ✅ Yes, same script as H2 |
| H4 | 🔴 High | Internet down → dispatcher can't reach own command center | ⏳ After Phase 5/6 deploy |
| M1 | 🟠 Med | Browser `EventSource` (SSE) can't send the JWT header | ⏳ Phase 3/4 |
| M2 | 🟠 Med | If Direwolf crashes, nothing restarts it | ✅ Yes, needs container |
| M3 | 🟠 Med | Deactivated user keeps access until token expires | ⏳ Phase 3 |
| T4 | ⚠️ Grading | ITSD 85 requires T4 logging; PRD dropped it | 📄 Decision, not a bug |
| L1 | 🟡 Low | Small Phase 2/3 design decisions | 📄 Decisions |

---

## 1. Is Docker required? (answered from the ITSD 85 Requirements PDF v1.1)

**Yes, it's mandatory.**

| Where in the PDF | What it says |
| --- | --- |
| §1.3 Learning Outcome 6 | "**Containerize** and deploy the complete system…" |
| §1.4 Deliverable 2 | Repo must contain "**Docker files**" |
| **DP1** | Frontend, API, DB run as **Docker containers** via one `docker compose up -d` |
| **DP6** | DB persists via a **Docker volume** |
| **T3** | Integration runs "in **its own container** on the server" |
| §5 Reference Architecture | DB and integration service never published outside the **Docker network** |
| Rubric criterion 7 | DP1–DP6 = **15 / 100** team points |

**Hypothetically, without that requirement:** for one laptop and one operator, Docker isn't technically needed. Without Docker and the VM, Direwolf could read the laptop's sound card directly, and the whole browser mic bridge would disappear (and with it H2 and H3). You'd lose the one-command deploy, CI parity, isolation, the easy T3 "stop the container" demo, and painless PostGIS setup.

**🎤 Defense answer:** *"Why does audio go through the browser?"* Because T3 and §5 require the integration (Direwolf) to live in its own container on the Docker network, and a container inside a VM has no sound card. The browser is the only part of the system that can reach the laptop's mic and speaker, so it acts as the sound card and ships raw PCM to the API.

---

## H1: `rf-gateway` freezes its own web server while decoding 🔴

- [ ] I've seen it fail
- [ ] I approve the fix

### Plain English
FastAPI runs `async def` endpoints on **one shared event loop**, like a single waiter serving every table. `decode_audio` in [routes.py](../rf-gateway/routes.py) is `async def`, but inside it calls **blocking** code: `time.sleep(...)` and `socket.sendto` in `decode_pcm_stream`, and `subprocess.run(atest …)` in `decode_wav_atest` ([gateway.py](../rf-gateway/gateway.py)). A blocking call inside `async def` makes the waiter stand still. **No other request is served until it finishes, including `GET /health`.**

### Why it matters
The backend's `/api/health` and the red **"RF Gateway Offline"** banner (T3) poll `rf-gateway /health`. If `/health` stalls while a decode is running, the UI could wrongly report the gateway as offline just because it's busy.

### See it fail yourself (no Docker needed)
1. Save this as `notes/repro_h1_blocking.py`:
   ```python
   """H1 repro: a blocking decode inside `async def` freezes /health."""
   import asyncio
   import sys
   import time

   sys.path.insert(0, "rf-gateway")  # run from itsd85/

   import httpx
   from fastapi import FastAPI
   from routes import router


   class SlowFakeGateway:
       """Stands in for DirewolfGateway; each decode blocks for 2 s (like atest on a long WAV)."""

       def health(self):
           return {"status": "ok"}

       def decode_pcm_stream(self, pcm_bytes, flush_silence_ms=0):
           time.sleep(2.0)  # blocking, just like time.sleep / subprocess.run in gateway.py
           return []

       def decode_wav_atest(self, wav_bytes):
           time.sleep(2.0)
           return []


   app = FastAPI()
   app.include_router(router)
   app.state.gateway = SlowFakeGateway()


   async def decode_request(client, t0):
       resp = await client.post(
           "/decode-audio?mode=stream",
           content=b"\x00\x00" * 960,
           headers={"content-type": "application/octet-stream"},
       )
       print(f"decode-audio -> HTTP {resp.status_code}, answered at {time.perf_counter() - t0:.2f}s")


   async def health_probe(client, t0):
       await asyncio.sleep(0.1)  # send /health 0.1 s after the decode starts
       resp = await client.get("/health")
       done = time.perf_counter() - t0
       print(f"health       -> HTTP {resp.status_code}, sent at 0.10s, answered at {done:.2f}s")


   async def main():
       transport = httpx.ASGITransport(app=app)
       async with httpx.AsyncClient(transport=transport, base_url="http://rf") as client:
           t0 = time.perf_counter()
           await asyncio.gather(decode_request(client, t0), health_probe(client, t0))


   asyncio.run(main())
   ```
2. **One-time setup.** The script needs `fastapi`, `httpx` and `pyham_ax25` in the same Python. `backend\.venv` has `pyham_ax25` but **not** fastapi/httpx, so make a venv for `rf-gateway`:
   ```powershell
   # from itsd85/
   python -m venv rf-gateway\.venv                      # isolated Python just for rf-gateway
   rf-gateway\.venv\Scripts\pip install -r rf-gateway\requirements.txt httpx
   ```
3. Run it from `itsd85/`:
   ```powershell
   rf-gateway\.venv\Scripts\python notes\repro_h1_blocking.py
   ```
4. **Expected (the failure).** `/health` was sent at 0.10 s, but it isn't answered until the decode finishes:
   ```text
   decode-audio -> HTTP 200, answered at 2.01s
   health       -> HTTP 200, sent at 0.10s, answered at 2.16s     ← frozen behind the decode
   ```
   **After the fix** (verified on a scratch copy of `routes.py` with the 2-line change):
   ```text
   health       -> HTTP 200, sent at 0.10s, answered at 0.15s     ← served immediately
   decode-audio -> HTTP 200, answered at 2.04s
   ```

### Optional: see it on the real container
```powershell
docker build -t safer247-rf-gateway ./rf-gateway
docker run --rm -p 8100:8100 --name rfgw safer247-rf-gateway
# Terminal 2: make a long (~120 s) noise WAV and decode it with atest
python -c "import wave,os; w=wave.open('long.wav','wb'); w.setnchannels(1); w.setsampwidth(2); w.setframerate(48000); w.writeframes(os.urandom(48000*2*120)); w.close()"
curl.exe -s -X POST "http://localhost:8100/decode-audio?mode=wav" -H "Content-Type: audio/wav" --data-binary "@long.wav"
# Terminal 3, while terminal 2 is still running: time /health
Measure-Command { curl.exe -s http://localhost:8100/health } | Select TotalMilliseconds
```
The real effect is smaller than the fake one, because atest is fast. The in-process script isolates the *mechanism*.

### Proposed fix (2 lines)
```diff
+from starlette.concurrency import run_in_threadpool
-            frames = gateway.decode_wav_atest(raw_bytes)
+            frames = await run_in_threadpool(gateway.decode_wav_atest, raw_bytes)
-            frames = gateway.decode_pcm_stream(pcm_bytes, flush_silence_ms=effective_flush)
+            frames = await run_in_threadpool(
+                gateway.decode_pcm_stream, pcm_bytes, flush_silence_ms=effective_flush
+            )
```
After the fix, re-run the same script. **health should be answered at about 0.15 s instead of about 2.16 s.** That before/after pair makes a good defense demo.

---

## H2: Two browsers streaming mic audio → neither decodes 🔴

- [ ] I've seen it fail
- [ ] I approve the fix (decide: enforced lease vs. "document only")

### Plain English
There is **one** Direwolf instance listening on **one** UDP audio channel. Direwolf is like a person listening to one long phone call: it expects the samples to arrive as one continuous waveform.

The always-on mic bridge sends audio in small chunks (for example every 200–500 ms). With **two** browser tabs or dispatchers streaming at the same time, the chunks arrive interleaved: `A1 B1 A2 B2 …`. Direwolf hears 200 ms of mic A, then 200 ms of mic B, and so on. The waveform is broken, so **both** packets fail the CRC check and are dropped.

`_stream_lock` in `gateway.py` doesn't prevent this. It only stops two requests from writing *at the same instant*. It can't stop chunks from different streams from taking turns. (The note in [TODO.md](../TODO.md) only covers two *whole WAV clips*, which do work.)

### See it fail yourself (needs the container)
1. Start the gateway: `docker run --rm -p 8100:8100 --name rfgw safer247-rf-gateway`
2. Save as `notes/repro_h2_h3_streams.py`:
   ```python
   """H2 + H3 repro: interleaved and out-of-order mic chunks break Direwolf decoding."""
   import wave

   import httpx

   BASE = "http://localhost:8100"
   CHUNK_MS = 200
   SILENCE_1S = b"\x00\x00" * 48_000


   def load_pcm(path):
       with wave.open(path, "rb") as w:
           assert (w.getframerate(), w.getnchannels(), w.getsampwidth()) == (48_000, 1, 2)
           return w.readframes(w.getnframes())


   def split(pcm, ms=CHUNK_MS):
       n = 48_000 * 2 * ms // 1000
       return [pcm[i : i + n] for i in range(0, len(pcm), n)]


   def send(client, data):
       r = client.post(f"{BASE}/decode-audio?mode=stream", content=data,
                       headers={"content-type": "application/octet-stream"})
       r.raise_for_status()
       return r.json()["frames"]


   def run(label, chunks):
       with httpx.Client(timeout=30) as client:
           send(client, SILENCE_1S)  # clear leftovers from previous runs
           frames, per_request = [], []
           for chunk in chunks:
               got = send(client, chunk)
               per_request.append(len(got))
               frames += got
           got = send(client, SILENCE_1S)  # flush the tail
           per_request.append(len(got))
           frames += got
       print(f"\n{label}\n  decoded {len(frames)} frame(s): {[f['tnc2'] for f in frames]}")
       print(f"  frames returned per request: {per_request}")


   A = split(load_pcm("rf-gateway/tests/fixtures/wavs/bcn_gps.wav"))  # "browser A"
   B = split(load_pcm("rf-gateway/tests/fixtures/wavs/qm_gps.wav"))   # "browser B"

   run("CONTROL: A then B, in order (one browser at a time)", A + B)

   interleaved = [c for pair in zip(A, B) for c in pair] + A[len(B):] + B[len(A):]
   run("H2: A and B interleaved (two browsers at once)", interleaved)

   swapped = A.copy()
   swapped[3], swapped[4] = swapped[4], swapped[3]
   run("H3: A with two chunks swapped (out-of-order fetches)", swapped)
   ```
3. Run from `itsd85/` (uses the same `rf-gateway\.venv` from H1): `rf-gateway\.venv\Scripts\python notes\repro_h2_h3_streams.py`
4. **Expected** (⚠️ *predicted from how Direwolf works, not yet run. Docker commands are yours to run, so record your real output here*):
   ```text
   CONTROL ...  decoded 2 frame(s)   ← both packets OK
   H2 ...       decoded 0 frame(s)   ← two simultaneous mics destroy each other
   H3 ...       decoded 0 frame(s)   ← one reordered pair is enough to lose the packet
   ```
   If CONTROL itself shows 0, check `docker logs rfgw` first. The test is only valid when the control passes.

### Proposed fix options
- **(a) RF Listener Lease (recommended):** only one browser session may stream at a time. It holds a lease with a heartbeat (about 10 s TTL). Other sessions get `409 RF_LISTENER_BUSY`, and the header shows *"RF listening on another station (user X)"* with a **Take over** button. This matches reality: one radio, one listening post.
- **(b) Document only:** a README/User Manual rule: *"only one dispatcher browser enables the mic."* Zero code, but nothing enforces it.
- *(Rejected: one Direwolf channel per browser. Far too complex for the benefit.)*

---

## H3: Mic chunks must arrive in order 🔴

- [ ] I've seen it fail (same script as H2, third result)
- [ ] I approve adding this to the Phase 4 mic-bridge design

### Plain English
Direwolf keeps its demodulator state across chunks. A packet that straddles two chunks still decodes fine, **as long as the samples arrive in the original order**.

If the browser fires a `fetch()` every 250 ms without waiting for the previous one, a slow request can be overtaken by the next one. The audio gets reordered and the packet is lost (the H3 line in the script above).

### Second detail: which response gets the frame?
Look at **"frames returned per request"** in the CONTROL run. The decoded frame usually shows up in a **later** request, often the final silence flush, not the chunk that contained the packet. That happens because `decode_pcm_stream` only waits 80 ms before collecting results. **That's fine**, as long as the backend treats every response as *"frames decoded since last time"* and just saves them. It must not try to match frames to chunks.

### Proposed design rule (Phase 4)
- The browser sends chunks **strictly one after another**: a single queue, at most 1 request in flight.
- Use about **500 ms (48 KB)** chunks.
- The backend persists whatever frames come back, whatever request they arrive with.

---

## H4: Internet outage → dispatcher locked out 🔴

- [ ] I understand it
- [ ] I approve documenting a local access path

### Plain English
SAFER 247 exists **for when connectivity fails**. But the dispatcher's only documented URL is the **public Cloudflare Tunnel** address. That traffic goes laptop → internet → Cloudflare → back into the same laptop's VM. If the LDRRMO's internet drops, Chrome can't reach the command center even though it's running on the same machine. Even when the internet works, the mic sends about 768 kbps of audio through Cloudflare and back.

### See it fail (only after the Phase 5/6 deployment exists)
1. Open `https://<your-domain>`. It works.
2. Turn off Wi-Fi or unplug the uplink and reload. **Fails.**
3. Open `http://localhost:8080` (VM port-forward 8080 → host 8080). **Works**, and the mic still works because browsers treat `localhost` as a secure context.

### Proposed fix
Document `http://localhost:8080` as the **operational** URL for the dispatch station, and the public URL for graders and remote supervisors.
⚠️ ITSD 85 §11 says the **defense demo must run from the public address, not localhost**. The localhost path is for real outages only.
Known limitation to mention: OpenStreetMap base tiles need internet. Polygons, markers and trails still render because they come from PostGIS.

---

## M1: SSE live updates vs. JWT auth 🟠 (Phase 3/4)

- [ ] I understand it

### Plain English
The browser's built-in `EventSource` (for `GET /api/v1/rf/events`) **cannot set an `Authorization: Bearer` header**. The two obvious workarounds are both bad:
- Put the token in the URL (`?token=…`). It ends up in access logs, which violates B9 ("no tokens in logs").
- Drop auth on SSE. Broken access control (Q4).

### See it fail (Phase 4, browser DevTools console, while logged in)
```js
const es = new EventSource('/api/v1/rf/events');   // no way to pass headers
es.onerror = () => console.log('SSE failed: 401, no Authorization header sent');
```

### Proposed fix
- Use `@microsoft/fetch-event-source` (MIT). It's SSE over `fetch`, so it *can* send the Bearer header.
- Send a heartbeat comment every 15 s (Cloudflare drops idle streams after about 100 s).
- Run uvicorn with **one worker**. The SSE broadcaster, login rate limiter and listener lease all live in memory. This is a documented trade-off for a single-laptop deployment.

---

## M2: Direwolf crash is never recovered 🟠

- [ ] I've seen it fail
- [ ] I approve the fix

### Plain English
`DirewolfSupervisor` starts Direwolf once. If the process dies (crash, OOM, killed), `/health` says `degraded` **forever**. The KISS client keeps retrying, but nothing restarts Direwolf itself.

### See it fail yourself (needs the container)
```powershell
docker run --rm -p 8100:8100 --name rfgw safer247-rf-gateway
# Terminal 2:
curl.exe -s http://localhost:8100/health          # note "direwolf_pid": <N>, status "ok"
docker exec rfgw sh -c "kill <N>"                  # simulate a crash
Start-Sleep 10; curl.exe -s http://localhost:8100/health
```
**Expected (the failure):** `"status":"degraded","direwolf_running":false` and it **never** returns to `ok`, even after minutes.

### Proposed fix
A small watchdog thread in `DirewolfGateway` checks `supervisor.is_running` every 2 s and restarts Direwolf, with backoff up to 30 s. It also adds a `restarts` counter to `/health`. After the fix, the same steps should show `ok` again within a few seconds.

---

## M3: Deactivated user keeps access until the token expires 🟠 (Phase 3)

- [ ] I understand it

### Plain English
A JWT is a signed "ticket". The server trusts it without asking the database. If the admin deactivates or demotes a user, that user's existing access token still works for up to **1 hour**, and their refresh token can mint new ones for up to **7 days**.

### See it fail (once Phase 3 auth exists)
1. Log in as `dispatcher` and copy the `access_token`.
2. As `admin`, `PATCH /api/v1/users/{id}` with `{"is_active": false}`.
3. Call `GET /api/v1/auth/me` with the old token. **It still returns 200** (the failure).

### Proposed fix
In `get_current_user`, load the user row on every request. Reject it if `is_active = false`, and take `role` from the DB, not the token. Also check `is_active` on `/auth/refresh`.

---

## T4: Required by ITSD 85, but excluded in PRD ⚠️ (decision, not a bug)

- [ ] I've checked with the instructor

ITSD 85 §3.6 **T4**: *"Each use is recorded for traceability (input reference, output, confidence or score, model/version, timestamp, user)."* It's a listed minimum requirement. Rubric criterion 8 (10 pts) mentions "logged" in its *Excellent* descriptor.

[PRD.md](../PRD.md) and [AGENTS.md](../AGENTS.md) say *"T4 omitted by scope choice"* and *"NO `rf_telemetry_logs`"*.
**Action:** confirm with the instructor whether that exclusion was approved (ideally in writing). If not, it's a grading risk on criterion 8. (Agents are not allowed to add it unless you change AGENTS.md/PRD.)

---

## L1: Small decisions to make before Phase 2/3 🟡

| Item | Recommendation |
| --- | --- |
| HQ coords exist in both `.env` and `system_settings` | Env values **only seed** the DB. After that, `system_settings` is the single source of truth. |
| "Latest beacon per responder" query | Add index `responder_locations (responder_id, recorded_at DESC)` in `0001_initial_schema`, and use `DISTINCT ON`. |
| Request size limits (Q4) | Cap `/rf/audio-ingest` at about 2 MB and WAV upload at about 10 MB (Caddy + backend). |
| Sync vs async SQLAlchemy | Sync SQLAlchemy 2.0 + `def` endpoints (easier to explain). Only SSE is `async`. |
| Caddy + Nginx double hop | Keep. It matches the ITSD 85 §7 layout. |

---

## Alternatives considered (why the current design wins)

| Alternative | Verdict |
| --- | --- |
| Demodulate in the browser (JavaScript DSP) | ❌ Violates T2 (client must not hold the "model"/DSP). Home-grown and untested. |
| Direwolf on the Windows host sound card | ❌ Violates T3 ("own container on the server") and §5. |
| WebSocket audio instead of chunked POST | ⚖️ More efficient and naturally ordered, but POST is simpler to test and explain. Keep POST + sequential queue (H3). |
| Merge `rf-gateway` into `backend` | ❌ Breaks T3 "own container" and the fallback demo. |
| Server-rendered monolith | ❌ F1 requires a separate client app. |

---

## Open questions (answer when you come back)

1. What is the **real submission deadline**? PRD says Dec 1, 2026, but only Phases 0–1 are done.
2. H2: **enforced listener lease** or **document-only** rule?
3. T4: did the instructor approve excluding it?
