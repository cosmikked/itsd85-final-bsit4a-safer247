# SAFER 247 (ITSD 85 Edition) — Project Context

> **Purpose of this file.** A self-contained briefing so another agent (or a new teammate) can answer questions about *what problem this project solves, what the solution is, how it works, how it is built, and how well it is verified*, at the level needed to help write a formal system paper (the ITSD 85 D1 System Documentation and D4 IEEE-style research paper).
>
> **Snapshot date:** 2026-12-07 (repo at 91 commits, first commit 2026-11-29). Facts below were read from the repository's source, specs and notes on that date. Nothing was executed, so **no test results, coverage figures or live-deployment claims are made here** — see §15 for what is and is not verified.
>
> **How to trust this file.** Where documents disagree, the order of authority is: (1) the code, (2) `PRD.md` (revision 2026-12-05, "locked specification"), (3) `notes/FLOWS.md` and `notes/BUILD_PHASES.md`, (4) older notes. Stale or conflicting documents are listed in §16.

---

## 1. Project identity

| Item | Value |
| --- | --- |
| **Title** | SAFER 247: An APRS Radio-Frequency Emergency Messaging and PostGIS Command Center System |
| **Edition** | "ITSD 85 Edition" — a rebuild of earlier SAFER 247 work, built clean inside `itsd85/` |
| **Course** | ITSD 85 — Special Topics in Software Development, BS Information Technology, College of Information Sciences and Computing, AY 2026–2027 first semester |
| **Instructor** | Rinante M. Buntod |
| **Team size rule** | 2–3 students (course rule); the repo does not name members |
| **Target organisation** | LDRRMO (Local Disaster Risk Reduction and Management Office), San Fernando, Bukidnon, Philippines |
| **Target dates** | PRD says completion 2026-12-01; `notes/app-first-strategy-plan.md` names a 2026-12-03 defense |
| **Repo root (dev machine)** | `C:\Projects\capstone2026\safer247\itsd85` |
| **Course requirement document** | `notes/ITSD85_Final_Project_Requirements_and_Guidelines (2).pdf` (v1.1, issued 2026-10-20) |

The name "SAFER 247" is never expanded in the repository, so do not invent an acronym.

**Relationship to earlier projects (important for provenance claims).** Three sibling folders exist outside this repo: `../web/`, `../radio-web/`, `../mobile/`. Rules in `AGENTS.md`:
- `../web/` is **never** read or reused.
- Only the verified Python APRS codecs from `../radio-web/backend/radio/` were reused (`protocol.py`, `aprs_rx.py`, `codecs/*`).
- The Android radio layer (`aprs-core`, `radio/`, `RadioViewModel`) was copied **once** from `../mobile/`, which stays frozen; the Android UI was rebuilt from scratch.

---

## 2. Problem statement

### 2.1 Background
During disasters (typhoons, floods, landslides, fires) in rural Philippine municipalities, cellular networks and internet access often fail first. The LDRRMO in San Fernando, Bukidnon coordinates response across **24 barangays** (the smallest local government unit). When data networks are down, field responders can still carry handheld VHF/UHF radios, but plain voice traffic gives the command center no structured record, no map, and no way to see where responders are.

### 2.2 Problem
1. **Communication gap:** smartphone-style reporting (apps, chat, SMS) stops working when cellular/internet connectivity fails, exactly when reports matter most.
2. **Situational-awareness gap:** voice radio produces no structured incident log, no geographic context (which barangay? how far is the nearest unit?), and no responder tracking.
3. **Coordination gap:** dispatchers assign units from memory or paper; there is no single "report → assign → track → close" record with timestamps.

### 2.3 Gap the system fills
It keeps the *field side fully offline* by carrying structured messages as **audio over the radio channel** (APRS packets modulated as 1200-baud Bell 202 audio tones), while giving the *command center* a modern web application with a GIS database. The only network the field needs is the radio channel; the web platform runs at HQ.

### 2.4 Objectives (derived from `PRD.md` §1–§2; the repo has no separate "objectives" section)
- **General:** enable offline structured emergency messaging between Android responders and a PostGIS-backed web Command Center for LDRRMO San Fernando.
- **Specific:**
  1. Let responders send incident reports, quick messages and location beacons from an Android phone with no cellular/internet, as radio-channel audio.
  2. Decode that audio at HQ, classify it, and persist it with the matching barangay resolved automatically from GPS.
  3. Support a single operational loop: **Report → Assign → Track → Close**, with PostGIS ranking of the nearest active responder.
  4. Let HQ transmit dispatches/broadcasts back to the field as audio.
  5. Meet the ITSD 85 baseline: REST API with OpenAPI, role-based access, migrations, tests, Docker, CI/CD, public HTTPS.

### 2.5 Scope and limitations
**In scope (v1.0):** see §3 and §4. **Explicitly out of scope** (locked in `PRD.md` §2.2 and `AGENTS.md` §3): SSTV/PD90 image transmission, OpenCV/image enhancement, any AI/ML/LLM, a `viewer` role or public map, overdue-beacon alert engine, new RF wire tags (`[CFG]`, `[DSP]`, `[ACK]`, `[ID]`), mobile HTTP/online sync, Roster-Sync or Catalog-Sync QR, `verified` incident status, multi-responder assignment, XLSX export, photo attachments, barangay create/delete or polygon editing, `rf_telemetry_logs`/T4 traceability table.

**Inherent limitations** worth stating in a paper:
- One shared half-duplex channel; acoustic coupling is lossy; decode success is probabilistic.
- RF messages are **plaintext and unauthenticated** by design ("Plaintext Broadcast Only"); the only filter is the fixed `S247` AX.25 source (a network label, not a security control).
- No delivery acknowledgement at the protocol level. "Sent" means *our device finished playing the audio*, not that HQ received it.
- Single-site, single-laptop deployment (see §13).
- Message length is small (≤175 chars for quick messages, ≤155 for incident descriptions).

### 2.6 Significance
Gives a local government office a low-cost, free/open-source way to keep structured, geo-tagged emergency reporting working when data networks are down, using radio hardware or even acoustic phone-to-laptop coupling for demonstration.

---

## 3. Solution overview

SAFER 247 has **two layers**:

1. **Field-to-Command layer (offline).** An **Android app** used by responders in airplane mode. It encodes messages into APRS/AX.25 frames, modulates them to Bell 202 AFSK audio and plays them; it also listens through the microphone and decodes incoming audio. Audio travels over VHF/UHF radio or, for demos, through the air between phone speaker and laptop microphone.
2. **Command Center web platform.** A React single-page app + FastAPI backend + PostgreSQL/PostGIS database + a containerised **`rf-gateway`** running Linux **Direwolf** (software TNC). The dispatcher's browser acts as the "sound card": it captures microphone audio and plays outgoing audio.

**Core operational loop (the whole product serves this):**

```text
 REPORT ──────────▶ ASSIGN ───────────▶ TRACK ─────────────▶ CLOSE
 phone [IR] or      dispatcher picks    phone [BCN] beacons   dispatcher resolves
 dispatcher form    a PostGIS-ranked    on the live map       or dismisses
                    nearest responder;
                    optional DISPATCH
                    message over radio
```

Everything else (broadcast messaging/templates, user admin, incident-type admin, settings, RF test page) is supporting back-office.

---

## 4. Users and roles

| Role | Platform | Persona | What they can do |
| --- | --- | --- | --- |
| `responder` | Android app (offline, no login) | Firefighter, medic, rescue volunteer | Send incident reports, quick messages, location beacons; receive HQ broadcasts and `DISPATCH` alerts; one-tap "EN ROUTE" ack; search the feed |
| `dispatcher` | Web | LDRRMO radio operator | Monitor incoming RF, triage incidents, dispatch/reassign one responder, track beacons on map, add notes, resolve/dismiss, send broadcasts, export CSV/PDF |
| `admin` | Web | Operations chief / IT admin | Everything a dispatcher can do **plus**: onboard/edit/delete responders and print onboarding QR cards, approve unregistered call signs, manage web users, manage incident types, hard-delete incidents/templates, edit HQ settings |

Roles are enforced **server-side on every protected route** (HTTP 403 in the unified error format) and mirrored in the UI (menus/buttons hidden). Responders have **no web account**; their identity on the wire is their **call sign** (e.g. `FIRE-01`). There is no public registration and no unauthenticated map.

Key permission splits (from `PRD.md` §3.2): dispatcher is read-only on responders; `DELETE` of incidents and advisory templates, all `users`, onboarding, and incident-type writes are admin-only.

---

## 5. How it works

### 5.1 Radio wire protocol (locked; must stay compatible between phone and backend)

| Parameter | Value |
| --- | --- |
| Audio | 48,000 Hz, mono, signed 16-bit little-endian PCM |
| Modulation | Bell 202 AFSK, 1200 baud (1200 Hz mark / 2200 Hz space), NRZI, HDLC framing, CRC-CCITT FCS |
| AX.25 | UI frame (control `0x03`, PID `0xF0`), destination `APRS`, **fixed source network `S247`** (any SSID 0–15; non-`S247` frames dropped), info field ≤ 256 bytes |
| APRS position prefix | `/<HHMMSS>h<DDMM.mm><N|S>/<DDDMM.mm><E|W>><TAG><BODY>` (symbol `>` responder, `-` HQ) |
| No-GPS fallback | `:ALL      :<TAG><BODY>` (rejected for beacons; allowed for QM and IR) |
| TXDELAY / tail | 600 ms preamble flags, ~50 ms tail |

**Exactly three message tags** (a fourth is forbidden):

| Tag | Format | Meaning / limits |
| --- | --- | --- |
| `[BCN]` | `[BCN\|<SENDER>]` + GPS in the APRS prefix | Location beacon |
| `[QM]` | `[QM\|<SENDER>]<TEXT>` | Quick message, ≤ 175 printable ASCII chars |
| `[IR]` | `[IR\|<SENDER>\|<TYPE_NAME>\|<RPT_ID>]<DESC>` | Incident report; `<TYPE_NAME>` 1–24 chars (no `\|`, `[`, `]`); `<RPT_ID>` like `RPT-4A9K2M`; description ≤ 155 chars. Worst case 253 ≤ 256 bytes |

Conventions riding on `[QM]` with **no wire change**:
- HQ → phone: `[QM|S247]DISPATCH <CALL_SIGN>: <Type> at <Barangay> (<RPT_ID>)`
- Phone → HQ: `[QM|<CALL_SIGN>]ACK <RPT_CODE> En route` (optional, one tap)

Type-name handling: five baseline names (`Fire`, `Flood`, `Vehicular Accident`, `Medical`, `Landslide`) plus legacy 3-letter RX aliases (`FRE`, `FLD`, `VEH`, `MED`, `LND`) from the older app; any other valid name is accepted and flagged `Unlisted: <name>` rather than dropped. Matching is case-insensitive.

### 5.2 Receive path (phone → HQ) — "RX"

```text
Phone speaker ──audio──▶ Laptop mic (Chrome, 48 kHz, EC/NS/AGC off)
   AudioWorklet → 500 ms PCM16 chunks → POST /api/v1/rf/audio-ingest
   FastAPI → rf-gateway POST /decode-audio (UDP :7355 → Direwolf → KISS :8001)
   frames come back as JSON → backend classifies them:
     • source ≠ S247 or invalid tag → dropped (counted, never stored)
     • sender uppercased/trimmed → responder looked up, or auto-created
       with is_registered = false (never drop a packet from an unknown phone)
     • GPS present → PostGIS ST_Contains resolves the barangay
     • [IR] → match type (aliases → baseline; case-insensitive name; else NULL +
              raw name kept, badge "Unlisted") → upsert on (responder, report_code)
              → incident_reports(status=open)
     • [QM] → 15 s echo dedup → messages; "ACK <RPT>" also appends an incident note
     • [BCN] → 15 s echo dedup → messages + responder_locations; last_seen_at updated
   one DB commit for the whole batch, then SSE events published
Browser (SSE /api/v1/rf/events) → toasts, lists, map and dashboard refresh
```

Design rules that matter in Q&A: retransmitted `[IR]` packets are **idempotent** (same `(responder_id, report_code)` never duplicates); identical `[QM]`/`[BCN]` inside ~15 s are treated as echoes; deactivated responders' packets are still stored (they are only excluded from assignment pickers); unknown type names never get auto-added to the catalogue (stops prank/junk pollution).

### 5.3 Transmit path (HQ → phones) — "TX"

```text
Dispatcher: Dispatch (checkbox "Also send dispatch over radio", default on)
            or Messages composer (≤175 chars, optional Advisory Template, HQ or map-pin GPS)
 → backend validates, builds [QM|S247]… with HQ symbol "-" → AX.25 bytes
 → inserts messages row (status queued) + transmission attempt
 → POST rf-gateway /encode-afsk {ax25_hex, txdelay_ms, txtail_ms}   (5 s timeout)
 → returns WAV → API returns it base64 → browser plays it on the laptop speaker
   (microphone muted while playing + 500 ms tail, to avoid decoding our own TX)
 → status: queued → audio_complete       attempts logged (1, 2, 3 …)
If rf-gateway is down: message stays `queued`, API returns normally, UI shows an
offline banner, and "Resend" works once the gateway is back (requirement T3).
```

Dispatching **sets the incident to `dispatched` immediately** — it never waits for an acknowledgement. Radio is optional; a dispatcher may dispatch by voice and leave the checkbox off.

### 5.4 Incident lifecycle

```text
 open ──dispatch──▶ dispatched ──resolve──▶ resolved
  │  ▲                │  ▲  └─reassign─┘         
  └──┴───dismiss──────┴──────────────▶ dismissed   (false alarms/pranks)
```

- One assignee at a time; **reassign** while `dispatched` sends a new DISPATCH and auto-adds the note `Reassigned A → B`.
- Dispatching is the human verification step (there is no `verified` status; migration `0002` removed it).
- Only the dispatcher/admin resolves; the phone is never told about status changes.
- Dismissed incidents are kept out of "resolved" KPIs; admins may hard-delete spam.

### 5.5 Responder onboarding

Admin creates a responder (call sign auto-uppercased and **immutable**), then prints an **identity-only onboarding QR**: `S247:1:{"t":"onboard","r":{"cs":"FIRE-01","dn":"Juan Dela Cruz","tm":"Fire"}}`. The phone scans it offline and locks the call sign. A secondary "no card? enter call sign" fallback exists; packets then appear at HQ as **Unregistered Call Sign** until an admin approves in one click. The QR carries no peer list: phones discover teammates from sender call signs seen over RF. HQ is always sender `S247` and shown as **Command Center** on phones.

### 5.6 Tracking

Phone "Beacon" tab: one-shot, or repeat every 5 min for 15/30/60 min (first beacon immediately), skipped with a visible notice if the phone's GPS fix is older than 15 minutes. HQ stores each beacon as a point; the web map shows the latest pin and a trail (default last 2 h); the nearest-responder ranking uses each responder's **latest** beacon.

---

## 6. System architecture

### 6.1 Logical architecture

```text
┌──────────────── FIELD (offline) ────────────────┐        ┌──────────── COMMAND CENTER ─────────────┐
│ Android app (Kotlin + Compose)                  │        │ Chrome SPA (React)                      │
│  • aprs-core: javAX25 AFSK modem + APRS codec   │  audio │  • Mic bridge (AudioWorklet, 48 kHz)    │
│  • Room, DataStore, CameraX+ZXing, GPS          │◀══════▶│  • Speaker playback of TX WAVs          │
│  • foreground service keeps listening           │ (radio │  • Leaflet map, charts, exports         │
└─────────────────────────────────────────────────┘ or air)└───────────────┬─────────────────────────┘
                                                                            │ HTTPS /api/v1/* + SSE
                                                       ┌────────────────────▼─────────────────────────┐
                                                       │ FastAPI backend (Python 3.12, sync SQLAlchemy)│
                                                       │  auth/RBAC · REST · RX classify · TX encode   │
                                                       │  SSE broker · PostGIS queries · logging       │
                                                       └───────┬───────────────────────┬──────────────┘
                                                               │ SQL                    │ HTTP (internal only)
                                                  ┌────────────▼─────────┐   ┌──────────▼─────────────┐
                                                  │ PostgreSQL 17+PostGIS │   │ rf-gateway (container) │
                                                  │ 11 tables, GiST idx   │   │ FastAPI :8100 +        │
                                                  └──────────────────────┘   │ Direwolf (RX decode)   │
                                                                             │ + Python AFSK encoder  │
                                                                             └────────────────────────┘
```

### 6.2 Component responsibilities

| Component | Responsibility | Key constraint |
| --- | --- | --- |
| **Browser SPA** | UI, auth, mic capture, speaker playback, SSE, exports | **Zero DSP in the browser** — only raw PCM capture/forwarding (requirement T2: technology reached only through the REST API) |
| **Backend** | Single entry point: REST, auth, validation, APRS L3/L4 codecs, persistence, PostGIS, SSE | Everything the UI does goes through `/api/v1/*` |
| **rf-gateway** | Direwolf supervisor + KISS client, WAV/PCM decode (`/decode-audio`), AFSK modulation (`/encode-afsk`), `/health` | Own container, internal port `:8100`, never exposed publicly (T2/T3) |
| **PostgreSQL + PostGIS** | System of record; spatial predicates and ranking | Schema changes only via Alembic |
| **Android app** | Offline radio client | Wire-compatible with the backend codecs |

**Why audio goes through the browser (a frequent defense question):** the requirements force the integration (Direwolf) into its own Docker container on a VM; that container has no sound card. The browser is the only component that can reach the laptop's microphone and speaker, so it acts as the sound card and ships raw PCM to the API.

**Why Docker at all:** course requirements DP1/DP6/T3 require a one-command containerised stack, a persistent DB volume, and the integration in its own container (`notes/architecture-review.md` §1).

### 6.3 Target deployment topology (specified; not yet built — see §14)

```text
Android phone (airplane mode) ══ AFSK audio ══▶ Chrome on Windows laptop
Ubuntu VM on that laptop: `docker compose up -d`
  tunnel (cloudflared) ─▶ proxy (Caddy, only open port :8080)
                            ├─ /      ─▶ web (Nginx, built React)
                            └─ /api/* ─▶ api (FastAPI :8000)
                                           ├─▶ db (postgis, named volume db-data)
                                           └─▶ rf-gateway (:8100)
GitHub Actions self-hosted runner on the VM: PR = lint+tests; merge to main = migrate + deploy + /api/health SHA check
```

### 6.4 Current local development topology (working today per README)

| Process | Where | Port |
| --- | --- | --- |
| PostgreSQL 17 + PostGIS (`postgis/postgis:17-3.5-alpine`) | Docker container `safer247-postgis-dev` | `127.0.0.1:5433` |
| rf-gateway (Direwolf) | Docker container `safer247-rf-gateway-dev` | `127.0.0.1:8100` |
| FastAPI (`uvicorn --reload`) | native Windows venv | `127.0.0.1:8000` |
| Vite dev server (proxies `/api/*` to :8000, including SSE) | native Windows | `localhost:5173` |

---

## 7. Technology stack and rationale

| Layer | Technology | Why (from specs/code) |
| --- | --- | --- |
| Web frontend | React 19, Vite 6, TypeScript 5.8, Tailwind CSS 4, shadcn/ui on `@base-ui/react`, react-router 7, Sonner toasts, Lucide icons | Separate SPA required (F1); responsive to 360 px (F4); accessible components (F6) |
| Maps / charts / QR / export | Leaflet 1.9 + react-leaflet 5 (OpenStreetMap tiles), Recharts 3, `qrcode.react`, jsPDF + jspdf-autotable (CSV is built client-side) | Free, no API keys; client-side printable QR works offline |
| Backend | Python 3.12, FastAPI, Uvicorn, Pydantic Settings, **synchronous** SQLAlchemy 2.0 + `psycopg` v3 | Sync endpoints are faster to write and easier to explain in defense; avoids async-ORM pitfalls (`app-first-strategy-plan.md`) |
| Auth | Argon2id (`argon2-cffi`), JWT HS256 (`PyJWT`), access 60 min / refresh 7 days | B3/Q4 |
| Database | PostgreSQL 17 + PostGIS 3.5, GeoAlchemy2, Alembic | Real spatial SQL (`ST_Contains`, `ST_Distance`), versioned migrations (D2) |
| Radio gateway | Linux Direwolf 1200-baud modem (RX), `pyham_kiss`, `pyham_ax25`, own pure-Python Bell 202 modulator (`rf-gateway/afsk.py`) | Free, proven TNC; headless via `ADEVICE0 UDP:7355 null` so no sound card is needed in Docker |
| Android | Kotlin 2.2.10, AGP 9.3.3, Jetpack Compose (BOM 2026.02.01), Room 2.8.5, DataStore, CameraX 1.6.2 + ZXing core 3.5.4, navigation-compose; `javAX25` (Java) for the AFSK modem; `minSdk 26`, `targetSdk 35` | ZXing is a classical decoder, chosen over ML Kit because the project forbids ML |
| Quality | pytest + pytest-cov, Ruff (rules E,F,I,UP,B; line length 100), ESLint, JUnit for Kotlin | Q1–Q3 |
| Delivery (planned) | Docker Compose, Caddy, Cloudflare Tunnel, GitHub Actions self-hosted runner | DP1–DP6 |

**Enabling technologies (course T1):** *APRS RF signal processing* and *PostGIS geospatial intelligence*. The project states it uses **no AI/ML** of any kind.

**Licensing note:** Direwolf, javAX25 and PostGIS are GPL-family; `README.md` carries an open-source credits table. The project's own license is not stated anywhere in the repo.

---

## 8. Backend design

### 8.1 Module map (`backend/app/`)

| Path | Role |
| --- | --- |
| `main.py` | App factory; CORS allow-list; request-logging middleware; mounts 12 routers; docs at `/api/docs`, spec at `/api/openapi.json` |
| `api/` | `auth`, `dashboard`, `incident_reports` (largest: CRUD, dispatch, nearest-responders, notes), `responders`, `messages`, `advisory_templates`, `rf` (status, audio-ingest, SSE), `users`, `barangays`, `incident_types`, `settings`, `health` |
| `core/` | `config` (typed `.env`), `security` (Argon2, JWT, `require_auth`, `require_admin`), `errors` (unified error envelope), `pagination` (list envelope), `rate_limit`, `logging` |
| `db/` | `models.py` (11 tables), `session.py`, `seed.py` (idempotent) |
| `radio/` | APRS codecs: `protocol.py`, `aprs_rx.py`, `aprs_tx.py`, `codecs/{safer_tag,position,message,tnc2}.py` |
| `services/` | `rf_rx.py` (classify/dedup/persist), `rf_tx.py` (encode + gateway call + queued fallback), `rf_events.py` (SSE broker), `gis.py` (`ST_Contains` helper), `qr_catalog.py` (reads runtime settings; builds onboarding QR payload) |
| `alembic/versions/` | `0001` initial schema, `0002` remove `verified` status, `0003` remove catalog settings, `0004` distinct incident-type colours |

### 8.2 API conventions (course B1–B9)
- Base `/api/v1/*`; plural hyphenated resources; `201` + `Location` on create; `204` on delete; ISO-8601 UTC timestamps (UI formats to Asia/Manila).
- **Unified errors:** `{ "error": { "code", "message", "details" } }` for 400/401/403/404/409/422/429/500; no stack traces on 500.
- **List envelope:** `{ "data": [...], "meta": { page, limit, total, total_pages } }` with `?page=&limit=&sort=&q=` plus resource filters.
- `GET /api/health` → `{status, version, database, rf_gateway}`. Returns **503 only if the database is down**; a stopped gateway gives HTTP 200 with `status: "degraded"` so the UI can show its banner.
- Request/error logging redacts `authorization`, passwords, tokens, cookies.

### 8.3 Endpoint groups (30 paths in `docs/03-api/openapi.yaml`)

| Group | Notable endpoints |
| --- | --- |
| Auth | `POST /auth/login` (rate limited), `/auth/refresh`, `GET /auth/me` |
| Dashboard | `GET /dashboard/summary` (KPIs, status/type/barangay distributions, timelines, RF status) |
| Incidents | CRUD; `POST /{id}/dispatch`; `GET /{id}/nearest-responders`; `GET/POST /{id}/notes` |
| Responders | CRUD (admin writes); `GET /{id}/onboarding-qr`; `GET /{id}/locations`; `GET /tracking` |
| Messages | list/detail; `POST` (compose + transmit); `POST /{id}/resend`; `exclude_kind` filter |
| Templates | CRUD (delete admin-only) |
| RF | `GET /rf/status`; `POST /rf/audio-ingest` (`mode=auto|stream|wav`, `flush_silence_ms`); `GET /rf/events` (SSE, 15 s keep-alive) |
| Admin/reference | users (admin CRUD); barangays (read; admin `PATCH` name/area only); incident-types (admin create/edit colour+description/delete unused custom); settings (HQ lat/lng, `tx_delay_ms`) |

### 8.4 Security design (course Q4/Q5)
Argon2id hashes; bearer JWTs with `type` claim (access vs refresh); every protected request re-loads the user from the DB and rejects inactive users, so deactivation takes effect before token expiry; server-side RBAC dependencies; in-memory sliding-window login limiter (default 5 failures / 60 s → `429` + `Retry-After`); parameterised ORM queries; strict CORS allow-list; `.env` is gitignored and `.env.example` lists every variable with dummy values; Caddy security headers are specified for the (unbuilt) proxy.

### 8.5 Live updates
An in-process, thread-safe **SSE broker** bridges synchronous ingest code to async streams (bounded queue per subscriber, oldest event dropped if a browser lags). Because the browser's `EventSource` cannot send an `Authorization` header, the frontend implements its own `fetch`-based SSE client with exponential backoff and a 45 s silence watchdog. Consequence: the broker and rate limiter assume **one API process**.

---

## 9. Database design (PostgreSQL 17 + PostGIS)

**11 tables** (UUID primary keys unless noted). Spatial columns use SRID 4326 with GiST indexes.

| Table | Purpose and key points |
| --- | --- |
| `users` | Web accounts; `role` ∈ {admin, dispatcher}; `is_active`; Argon2 hash |
| `barangays` | 24 official PSGC polygons (`MULTIPOLYGON` geometry) + centroid; loaded from `backend/data/san-fernando-barangays.geojson` |
| `incident_types` | Unique `name` (1–24 printable ASCII, immutable), `color_hex`, `is_system` (true for the 5 baselines, protected from deletion); `is_active` exists but is unused |
| `responders` | Unique uppercase immutable `call_sign`; `team_type`; `is_registered` (false = auto-discovered), `is_active`, `last_seen_at`, optional assigned barangay |
| `responder_locations` | Beacon history: geography point, `recorded_at` vs `received_at`, barangay, source message |
| `messages` | Incoming and outgoing packets; `raw_tnc2`; `decoded_payload` JSONB; optional location; `transmission_status` ∈ {received, queued, preparing, sending, audio_complete, failed, canceled} |
| `message_transmission_attempts` | Per-send audit log; unique `(message_id, attempt_number)` |
| `advisory_templates` | Reusable broadcast texts ≤ 175 chars |
| `incident_reports` | `report_code`; nullable `incident_type_id` + `raw_incident_type_name`; reporter `responder_id`; `assigned_responder_id`; barangay; location; `status` ∈ {open, dispatched, resolved, dismissed}; `source` ∈ {rf_aprs, manual}; lifecycle timestamps. **`UNIQUE(responder_id, report_code)`** gives idempotent RF dedup, plus a partial unique index on `report_code` for manual reports |
| `incident_notes` | Timeline entries (manual, RF-ACK auto-notes, reassign auto-notes) |
| `system_settings` | Key/value JSONB: `hq_latitude`, `hq_longitude` (default 7.9186, 125.3286), `tx_delay_ms` (600) |

**Seed data** (`python -m app.db.seed`, idempotent): 24 barangays; 5 baseline incident types; admin and dispatcher demo accounts (passwords come from `.env`); 5 sample responders (e.g. `FIRE-01`, `MED-01`) with beacon tracks; 4 advisory templates; 15 sample incidents across statuses; sample messages; settings. The Phase-2 exit check is that HQ coordinates resolve to barangay **Halapitan**.

**Schema docs:** `docs/02-architecture/database-schema.md` (table-by-table) and `schema.dbml` (paste into dbdiagram.io for the ERD). The `.md` still mentions the removed `verified` status twice; prefer `models.py` and the migrations.

### 9.1 PostGIS usage (the "geospatial intelligence" half of the enabling technology)
1. **Barangay auto-resolution:** `ST_Contains(boundary, ST_SetSRID(ST_MakePoint(lng, lat), 4326))` on every GPS-bearing incident or beacon (note PostGIS takes lng, lat).
2. **Nearest active responders:** latest beacon per responder (window function `row_number`) restricted to `is_active = true`, ranked by `ST_Distance` on `geography` (metres) from the incident point; results include distance and `busy_report_code` (the unresolved incident that responder is already assigned to — shown, not hidden).
3. **Map and dashboard queries** over the same spatial columns.

---

## 10. RF gateway (`rf-gateway/`)

- FastAPI service on `:8100`, started by a lifespan hook that launches and supervises **Direwolf** with a generated config (`MODEM 1200`, `ADEVICE0 UDP:7355 null`, `KISSPORT 8001`, `MYCALL S247`).
- `GET /health` – Direwolf process and KISS TCP status.
- `POST /decode-audio` – accepts raw PCM16 or WAV (binary or multipart). **Stream mode** feeds 20 ms (960-sample) UDP slices to Direwolf and reads frames from the KISS client; **WAV mode** uses Direwolf's `atest` decoder. Returns JSON frames for the backend to classify. A `_stream_lock` serialises concurrent stream requests so two clients do not interleave audio.
- `POST /encode-afsk` – takes `{ax25_hex, txdelay_ms, txtail_ms}` and returns a playable 48 kHz mono WAV from the project's own pure-Python Bell 202 modulator (HDLC bit-stuffing, FCS, NRZI).
- Blocking decode work is moved off the event loop with `run_in_threadpool` (fix for review item H1).
- Container: `python:3.12-slim` + `apt install direwolf`, non-root user, port 8100.
- Tests: 8 unit tests (`test_afsk.py`, `test_decoder.py`) plus an integration script `verify_roundtrip.py` that checks `/health`, the four Android test WAVs (`bcn_gps`, `ir_gps`, `qm_gps`, `qm_nogps`), and a TX→RX round trip.

---

## 11. Web frontend (`frontend/src/`)

**Screens (routes):** `/login`; `/` Dashboard; `/map`; `/channels` (the radio message log + composer; `/messaging` redirects here); `/incidents`, `/incidents/new`, `/incidents/:id`, `/incidents/:id/edit`; `/responders`, `/responders/:id`; `/templates`; `/rf-gateway` (health card, microphone card, WAV test uploader, decoded events); `/settings`; admin-only `/admin/users`, `/admin/incident-types`. The PRD counts 11 distinct screens against the course minimum of 8.

**Notable behaviours**
- **Always-on mic bridge** in the global header: AudioWorklet capture at 48 kHz mono, echo cancellation/noise suppression/auto-gain **off**, linear resample if the device runs at another rate, 500 ms PCM16 chunks, level meter, auto-mute during TX plus 500 ms, red "RF Gateway Offline" state. (Browsers need a click after reload before audio runs.)
- **Incident detail:** unverified-RF notice (responsible-use requirement T6), `Unregistered Call Sign` and `Unlisted: <name>` badges, mini-map, nearest-responder panel, dispatch/reassign with the radio checkbox, resolve/dismiss, notes timeline.
- **Live Map:** OpenStreetMap tiles, the 24 barangay polygons (GeoJSON), incident markers, responder markers with time-windowed trails; filters are kept in URL params. A separate heatmap layer called for in the PRD is **not implemented**: the word "heat" appears nowhere in `frontend/src` and there is no `leaflet.heat` dependency — do not claim it in a paper without building it.
- **Exports:** CSV and PDF only (client-side).
- **Design system:** "Slate — Sentinel" (`design/slate_sentinel_design_system.md`): off-white canvas, hairline borders, Inter for text, JetBrains Mono tabular numerals for coordinates/IDs, single crimson accent `#CC2444`. 17 static HTML prototypes live in `design/`.
- `frontend/_legacy-js/` is an abandoned earlier JS version (gitignored).

---

## 12. Android app (`mobile/`)

- Gradle modules: `:app` (UI, data, identity, location, radio service) and `:aprs-core` (javAX25 Java modem + Kotlin AFSK/AX.25/APRS codec + `AprsRx`/`AprsTx`).
- **Radio:** continuous `AudioRecord` capture (UNPROCESSED source) with a process-wide `RadioRepository`; a **foreground service** with a partial wake lock keeps listening with the screen off (service types `microphone`, plus `location` when permitted); half-duplex mute during TX + 500 ms; channel-busy detection (warn, never block); the speaker-playback timing "tail fix" is carried over from the earlier app.
- **Screens (PRD §8.1):** Onboarding (QR scan + manual fallback), Feed (`ALL`/`REPORTS`, pinned red Dispatch card with one-tap EN ROUTE), Report Detail, Your Message (Retransmit), Quick Message, New Report (six full-width type bands: 5 baseline + `Other`), Find (search + type + date filters), Beacon, Setup (call sign, permissions).
- **Persistence:** Room (newest 500 messages; DB schema v3 with migrations) and DataStore (identity, dispatch dismissal). Beacons are not stored as feed rows.
- **Behavioural details:** Retransmit reuses the same row and, for reports, the same report ID so HQ treats it as the same incident; a send waits ~20 s before retransmit because HQ drops identical `[QM]` inside 15 s; wording never claims delivery.
- Built and tested **locally with Gradle only** — not in CI. Unit tests cover the dispatch parser, message mapping, call sign, onboarding QR, position fix, beacon schedule, notification content, draft builders, retransmit, find filter, formatting, and (in `aprs-core`) AFSK round trip, dedup, body-length limits, incident type names.

---

## 13. Key design decisions and trade-offs

| Decision | Reason | Cost / risk |
| --- | --- | --- |
| Audio through the browser instead of a server sound card | Containerised integration has no sound card; browser reaches mic/speaker | Needs an open tab, user gesture after reload, careful mute logic; two tabs streaming corrupt each other's audio (review item H2 — mitigated by "use one tab") |
| No protocol-level ACK / no status feedback to phones | Keeps the wire at 3 tags; honest "fire-and-forget broadcast" model | Responders aren't told an incident was resolved; "SENT" only means audio played |
| Dispatch sets `dispatched` immediately | The dispatcher's decision is authoritative; radio is optional | HQ state can run ahead of what the field actually heard |
| `S247` source filter | Ignore unrelated amateur APRS traffic cheaply | A label, not authentication; anyone can transmit as `S247` |
| Never drop valid packets (auto-create unregistered responders, keep unlisted types) | Emergency data must not be lost to bookkeeping | Needs human review badges at HQ |
| Reports stay fixed at 5 types + `Other` on phones; no catalog sync | Phones stay 100% offline; no new wire tags | Custom types exist only at HQ; phones show unknown names in grey |
| Immutable call signs and type names | Call signs/type names are used on the wire and as keys | Typos require delete/deactivate + recreate |
| Synchronous SQLAlchemy + FastAPI `def` | Simplicity and explainability | Throughput limited by the thread pool; fine for one dispatcher |
| In-memory SSE broker and rate limiter | Zero extra infrastructure | Single-process only; state lost on restart |
| Free/open-source only | Course rule; zero cost | GPL obligations |

---

## 14. Delivery status (as found on 2026-12-07)

| Area | Status | Evidence |
| --- | --- | --- |
| Phase 0 scaffolding, Phase 1 rf-gateway, Phase 2 schema/seed | Done | Boxes ticked in `notes/BUILD_PHASES.md`; code present |
| Phase 3 backend API | **Code present for all 12 routers**; the Phase-3 router box and "S7 update tests" are still unticked | Source files; 4 Alembic migrations; `openapi.yaml` (exported 2026-12-04, before the 2026-12-05 simplification — re-export to be safe) |
| Phase 4 web frontend | Every route in §11 has a page component and the git log shows each being built; Phase 4 boxes are unticked; only unknown paths fall through to a "ComingSoon" placeholder | `frontend/src/features/*`, `router.tsx` |
| Phase M Android | M.0–M.12 ticked. M.13 (lock-screen notifications) is unticked although the latest mobile commit mentions lock-screen alerts; M.14 (credits) pending | `BUILD_PHASES.md`, `git log` |
| Phase 5 quality + containers + CI | **Not started**: no backend/frontend Dockerfiles, no root `compose.yaml`, no `deploy/Caddyfile`, empty `scripts/` (no backup/restore), `.github/workflows` holds only `.gitkeep`, no Vitest | directory listing, `package.json` |
| Phase 6 VM, tunnel, public HTTPS, release | Not done | `BUILD_PHASES.md` |
| Backend tests | 40 test functions across 7 files; **results and coverage not verified** (target ≥ 60%) | `backend/tests/` |
| rf-gateway tests | 8 unit tests + integration script; results not verified | `rf-gateway/tests/` |
| Frontend tests (course Q2) | None found | no test runner in `package.json` |
| T5 evaluation (stated metric on a test set) | No results in repo; PRD mentions "reproducible SNR/acoustic and PostGIS benchmark hooks" | — |
| User acceptance testing (SUS, ISO/IEC 25010, ≥ 5 users) | Not in repo | course doc §9.3 |

**Honest summary:** the core product (field app, RF gateway, backend, web UI, database) is largely built and wired; the course's *quality, containerisation, CI/CD, deployment and evaluation* deliverables are the main outstanding work.

---

## 15. Requirement and quality mapping (course IDs)

| IDs | Intent | How the design answers it |
| --- | --- | --- |
| F1–F6 | Separate SPA, ≥ 8 screens, validation, 360 px responsive, role-based UI, accessibility | React SPA; 11 screens; role-gated routes (`RequireRole`); labelled forms |
| B1–B9 | REST standards, CRUD, auth, RBAC, validation, pagination, OpenAPI, health, logging | §8 |
| D1–D4 | RDBMS with keys, migrations + seed, env credentials, tested backup/restore | Alembic + seed done; **backup/restore scripts not yet written** |
| Q1–Q5 | Tests ≥ 60%, frontend test, lint in CI, OWASP, no secrets | tests/lint config exist; CI and frontend tests pending |
| DP1–DP6 | Compose, reverse proxy, public HTTPS, CI/CD, branch ruleset, DB volume | specified, not built |
| T1–T3 | Enabling tech, accessed only via REST, free and containerised with fallback | APRS RF + PostGIS; browser → API → gateway; offline banner + `queued` fallback |
| **T4** | Record each use of the technology for traceability | **Deliberately omitted** (no `rf_telemetry_logs`); the course document requires it, so this is a grading risk to be decided |
| T5 | Evaluate the technology with a stated metric | Pending |
| T6 | Responsible use | "Unverified RF" notice on incidents; human dispatch decision; open-source credits |

Course documentation set the paper should feed: **D1** System Documentation (8 chapters, 40–80 pp.), **D2** User Manual, **D3** OpenAPI, **D4** 6–8 page IEEE-style research paper, **D5** README (`notes/` holds the PDF with the full outline; chapters: Introduction, Related Literature and Systems with ≥ 3 comparators, Requirements, Design, Implementation, Testing and Evaluation, Deployment, Conclusions; ≥ 15 references, ≥ 8 from the last 5 years).

---

## 16. Known issues, risks and documentation caveats

**Engineering review items** (`notes/architecture-review.md`, written 2026-12-01):
- H1 gateway freeze during decode — **fixed** (`run_in_threadpool` present in `routes.py`).
- H2 two browsers streaming simultaneously break decoding — **open**; mitigation is to run one dispatcher tab with the mic enabled.
- H3 out-of-order mic chunks — planned fix is a sequential queue in the mic bridge.
- H4 if the internet is down the dispatcher cannot reach a cloud-tunnelled command center — relevant to the Cloudflare Tunnel deployment; not yet addressed (a local-network URL would be the fallback).
- M1 SSE auth header — **solved** with the custom fetch-based client.
- M2 no Direwolf watchdog if it crashes — deferred.
- M3 deactivated users keep access — **solved** (`require_auth` checks `is_active` on every request).
- T4 omitted (see §15).

**Stale or conflicting documents — do not trust without checking code:**
- `mobile/docs/PROJECT_SPEC.md` describes the *earlier* scope including SSTV PD90 images, a mobile map exclusion and other items now removed; `PRD.md` supersedes it.
- `BUILD_PHASES.md` Phase 1–2 text records the pre-simplification schema (e.g. `verified` status, `catalog_version`); the "Simplification Backlog" at its top lists what changed. Its checkboxes lag the code.
- `AGENTS.md` lists SheetJS (`xlsx`) in the frontend stack although XLSX export is out of scope and not installed; the PRD says React 18+ while `package.json` has React 19.
- `docs/02-architecture/database-schema.md` still mentions `verified`.
- `PRD.md` §8 lists a "Barangay Polygon Heatmap" map layer that the current map code does not implement.

**Working rules for AI agents in this repo** (`AGENTS.md`) — relevant if the next agent will change anything:
- Read `PRD.md` and `notes/BUILD_PHASES.md` first; build one small increment at a time and explain it plainly ("teach-back").
- The developer runs setup, build, lint, test, migration, Docker and git commands personally; agents give the exact commands, explain them, and wait for the output. Read-only inspection is fine.
- Agents never run `git commit`/`push`/tag or open PRs; never fabricate test results or coverage; never edit `../mobile/`; never reintroduce excluded features.
- Never hard-code secrets; keep `.env.example` current (the real `.env` is gitignored and was deliberately not read for this document).

---

## 17. Likely questions and short answers

**What problem does it solve?** Structured, geo-tagged emergency reporting and dispatch for an LDRRMO when cellular/internet networks are down, using radio-channel audio instead of data networks.

**What is APRS and why use it?** Automatic Packet Reporting System — an amateur-radio packet format that already carries text and GPS positions in AX.25 frames at 1200 baud. It is small, robust, free, and decodable by open-source software (Direwolf), and it fits within a narrow voice-grade radio channel.

**Why a laptop microphone instead of a radio interface?** The demo and deployment are laptop-based and containerised; the browser microphone/speaker stand in for a radio's audio in/out. A real radio would be connected to the laptop's audio ports the same way.

**How does the system know where an incident is?** The phone attaches GPS to the APRS packet; PostGIS tests which of the 24 barangay polygons contains it. If there is no GPS (`:ALL` fallback) the incident has no location and no barangay; dispatchers can edit it.

**How is the nearest responder chosen?** From each active responder's most recent beacon, by geodesic (spheroid) distance in metres via `ST_Distance` on `geography` points. Busy responders remain listed with an "On RPT-x" label.

**What if the same packet is received twice?** Reports dedupe by `(responder, report_code)`; messages/beacons dedupe if identical within 15 s.

**What if an unknown phone transmits?** If it uses the `S247` network source, its packets are saved and the responder is created as Unregistered for admin approval. Non-`S247` traffic is ignored.

**What if the gateway is down?** Receive stops (red banner); transmit saves the message as `queued` and can be resent later; the API stays up (`degraded` health).

**Is it secure?** Web access is authenticated (Argon2 + JWT) and role-checked on the server. The *radio* side is deliberately open and unencrypted; HQ treats RF content as unverified until a dispatcher acts.

**Does it use AI?** No. Image/SSTV and ML features were explicitly excluded; QR scanning uses classical ZXing.

**How many users/incidents can it handle?** Not measured. Design assumes one site, one dispatcher laptop, one API process.

---

## 18. Glossary

| Term | Meaning |
| --- | --- |
| **APRS** | Automatic Packet Reporting System, a packet protocol for short messages and positions |
| **AX.25** | Link-layer packet protocol used by amateur packet radio; APRS uses its UI (unnumbered information) frames |
| **AFSK / Bell 202** | Audio frequency-shift keying: 1200 Hz = mark, 2200 Hz = space, at 1200 baud |
| **NRZI / HDLC / FCS** | Line coding, framing (flag `0x7E`, bit stuffing) and 16-bit CRC used on the packet |
| **TNC / KISS** | Terminal node controller (modem); KISS is a simple TCP/serial framing for talking to it |
| **Direwolf** | Open-source software TNC used for RX decode |
| **TNC-2 string** | Human-readable form of a packet (`SRC>DST:info`) |
| **Call sign** | Responder identifier on the wire (e.g. `FIRE-01`), stored uppercase |
| **`S247`** | Fixed AX.25 source label for the SAFER 247 network; HQ transmits as `S247` |
| **Barangay** | Smallest Philippine local government unit; San Fernando has 24 |
| **PSGC** | Philippine Standard Geographic Code |
| **LDRRMO** | Local Disaster Risk Reduction and Management Office |
| **PostGIS / SRID 4326** | Spatial extension for PostgreSQL / WGS-84 latitude-longitude coordinate system |
| **SSE** | Server-Sent Events, one-way server-to-browser push over HTTP |
| **RBAC** | Role-based access control |
| **VOX** | Voice-operated transmit; why transmissions start with a 600 ms preamble |
| **T3 fallback** | Course rule that the system keeps working (degraded) when the integration container is down |
| **Core loop** | Report → Assign → Track → Close |

---

## 19. Where to look (file index)

| Question | File(s) |
| --- | --- |
| Authoritative spec, roles, endpoints, screens | `PRD.md` |
| Flow diagrams and packet-safety table | `notes/FLOWS.md` |
| What is built vs pending | `notes/BUILD_PHASES.md`, `notes/TODO.md` |
| Design review and risks | `notes/architecture-review.md`, `notes/app-first-strategy-plan.md` |
| Agent rules | `AGENTS.md` |
| Local setup commands, library licenses | `README.md`, `.env.example` |
| Course rubric and paper outline | `notes/ITSD85_Final_Project_Requirements_and_Guidelines (2).pdf` |
| RX/TX logic | `backend/app/services/rf_rx.py`, `rf_tx.py`; `backend/app/api/rf.py`, `messages.py` |
| Wire codecs | `backend/app/radio/protocol.py`, `codecs/safer_tag.py`, `aprs_tx.py`, `aprs_rx.py` |
| Dispatch, nearest responders | `backend/app/api/incident_reports.py` |
| Auth and security | `backend/app/core/security.py`, `rate_limit.py`, `errors.py`, `logging.py` |
| Schema | `backend/app/db/models.py`, `backend/alembic/versions/`, `docs/02-architecture/` |
| API contract | `docs/03-api/openapi.yaml` (or live `/api/docs`) |
| Gateway | `rf-gateway/server.py`, `routes.py`, `gateway.py`, `direwolf.py`, `afsk.py` |
| Web app | `frontend/src/router.tsx`, `features/*`, `lib/mic-capture.ts`, `lib/sse.ts`, `lib/tx-audio.ts` |
| Android app | `mobile/app/src/main/kotlin/com/safer247/mobile/*`, `mobile/aprs-core/` |
| UI prototypes and design tokens | `design/*.html`, `design/slate_sentinel_design_system.md` |

**Local run order** (full commands in `README.md`): copy `.env.example` → `.env`; start the PostGIS container; build and start the rf-gateway container; in `backend/`: create venv, `pip install -e ".[dev]"`, `alembic upgrade head`, `python -m app.db.seed`, `uvicorn app.main:app --reload`; in `frontend/`: `npm install`, `npm run dev`; open `http://localhost:5173`. Health: `http://127.0.0.1:8000/api/health`; API docs: `/api/docs`.
