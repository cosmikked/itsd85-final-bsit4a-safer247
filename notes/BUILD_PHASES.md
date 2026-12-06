# SAFER 247 (ITSD 85 Edition) — Build Phases & Sprint Plan

> **Reference Spec:** [PRD.md](../PRD.md)  
> **Target Completion:** December 1, 2026  
> **Division of Labor:** Phases 0–5 and Phase M (Android app in `mobile/`) are built in `itsd85/` (ready to commit/PR); Phase 6 covers your Ubuntu VM, GitHub Actions runner, Cloudflare Tunnel, live acoustic verification with `../mobile/`, and `v1.0` release.

---

## Simplification Backlog (PRD revision 2026-12-05)

The PRD was simplified to the core loop **Report → Assign → Track → Close** (see [PRD.md](../PRD.md) §4.0 and [FLOWS.md](./FLOWS.md)). Phases 0–3 were built against the earlier spec, so the items below must be reconciled **before** the Phase 3 routers are checked off and before `openapi.yaml` is exported. The Phase 3–4 descriptions further down are updated to the new spec; Phase 1–2 text is kept as the historical record. Each item is its own increment (teach-back + developer-run commands per `AGENTS.md`).

### Backend / DB
- [x] **S1 — Alembic migration `0002`:** drop `verified` from the `incident_reports.status` CHECK (migrate existing `verified` rows → `open`), drop `verified_at`; update `models.py`, `seed.py` sample data, and the status enums/schemas.
- [x] **S2 — Remove catalog sync (+ S3 identity-only onboarding QR, migration `0003`):** delete `GET /settings/catalog-qr`, `catalog_version` writes/bumps, and the `catalog_version`/`beacon_interval_sec` seed keys; trim `system_settings` to `hq_latitude`, `hq_longitude`, `tx_delay_ms`.
- [x] **S3 — Identity-only onboarding QR (done together with S2):** `GET /responders/{id}/onboarding-qr` returns `S247:1:{"t":"onboard","r":{"cs","dn","tm"}}` only (`backend/app/api/responders.py`).
- [x] **S4 — RX type matching:** case-insensitive match against `incident_types.name` in `backend/app/services/rf_rx.py` (already existed); unmatched → `Unlisted: <name>` flag. Removed the `Inactive Responder` flag (packets still saved). Also dropped incident-type soft-deactivation (delete-unused only; `is_active` column kept, unused).
- [x] **S5 — Dispatch/reassign:** dispatch sets `dispatched` immediately; allow reassign while `dispatched` with auto-note `Reassigned A → B`; nearest-responders adds `busy_report_code`.
- [x] **S6 — Barangays:** restrict to `GET` + admin `PATCH` (`name`, `area_km2`); remove `POST`/`DELETE`.
- [ ] **S7 — Tests:** update `backend/tests/test_phase3_*.py` for S1–S6; re-run `ruff` + `pytest --cov=app`.

### Mobile (wire-compatible; no new tags) — superseded by **Phase M** below
> The Android app now lives in `itsd85/mobile/` (radio layer copied once from the frozen `../mobile/`). M1–M6 below are tracked as increments in **Phase M** (M1 → M.2, M2 → M.5, M4 → M.7, M3 → M.9, M5 → M.10, M6 → M.11); tick them there, not here.

- [ ] **M1** — Accept any 1–24 char `<TYPE_NAME>` on RX (currently dropped at `aprs-core/.../AprsRx.kt:97`); keep legacy aliases; unknown names show a neutral grey badge.
- [ ] **M2** — Onboarding: scan `S247:1` QR + secondary "No card? Enter call sign" fallback; remove hardcoded `Alpha-1` / `RPT-4A9K2M`.
- [ ] **M3** — New Report: 6 tiles (5 baseline + `Other` free text); no photo/SSTV UI.
- [ ] **M4** — Dispatch card + 1-tap ACK; label `S247` as "Command Center".
- [ ] **M5** — Beacon screen (prototype S10): one-shot + repeat every 5 min for 15/30/60 min; keep listening between beacons.
- [ ] **M6** — Retransmit on own sent messages/reports.

### Docs
- [x] PRD.md revised; AGENTS.md §3 aligned; `notes/FLOWS.md` added.

---

## Phase 0 — Project Scaffolding & Asset Import
**Goal:** Establish a clean, ITSD 85-compliant repo root inside `itsd85/` without touching `../radio-web/` or `../web/`.

- [x] Create directory layout (`backend/`, `rf-gateway/`, `frontend/`, `deploy/`, `docs/03-api/`, `scripts/`, `.github/workflows/`).
- [x] Copy official 24-barangay GeoJSON (`san-fernando-barangays.geojson`) into `backend/data/san-fernando-barangays.geojson`.
- [x] Copy verified Python APRS RX codecs from `../radio-web/backend/radio/` (`protocol.py`, `aprs_rx.py`, `codecs/*`) into `backend/app/radio/` (and strip SSTV/Windows-only paths).
- [x] Create root `.gitignore` (excluding `.env`, `.venv/`, `node_modules/`, `dist/`, `__pycache__/`, `.runtime/`) and `.env.example` with dummy values for every required variable (`Q5`).

**Exit Gate:** Clean folder structure exists; `san-fernando-barangays.geojson` and `radio/` codecs are in place; zero secrets committed.

---

## Phase 1 — `rf-gateway` Container (Linux Direwolf + Bell 202 AFSK HTTP Bridge)
**Goal:** Deliver the standalone, zero-cost enabling-technology container (`T1`, `T2`, `T3`) that runs purely on software PCM/WAV streams inside Linux Docker (zero Windows/VM sound-card dependencies).

- [x] Build `backend/app/radio/aprs_tx.py` (AX.25 UI frame + APRS `[QM]`/`[IR]`/`[BCN]` encoder matching `../mobile/aprs-core` 1-to-1).
- [x] Build `rf-gateway/Dockerfile` (Debian slim + `direwolf` + Python 3.12 + `pyham_kiss` + `pyham_ax25` + FastAPI/Uvicorn).
- [x] Implement `rf-gateway/server.py` (internal port `:8100`, never published outside Docker):
  - `GET /health` — reports Direwolf process + KISS TCP `:8001` status.
  - `POST /decode-audio` — accepts 48 kHz mono `PCM16` / WAV audio, feeds Direwolf UDP `:7355` (or headless `atest` fallback), captures decoded AX.25 frames over KISS, and returns parsed JSON packets.
  - `POST /encode-afsk` — modulates an outgoing AX.25/APRS frame into a 48 kHz mono `PCM16` Bell 202 AFSK WAV (600 ms TXDELAY lead-in + closing flags).
- [x] Verify round-trip audio decoding against `../mobile/aprs-core/build/test-wavs/` (`bcn_gps.wav`, `ir_gps.wav`, `qm_gps.wav`, `qm_nogps.wav`).
- [x] **Dynamic Incident Type & `S247` Source Filter Codec Update (Pre-Phase 2):** Update `backend/app/radio/protocol.py`, `safer_tag.py`, and `aprs_rx.py` so `[IR]` carries 1–24 char human-readable `<TYPE_NAME>` (`≤ 155`-char `[IR]` description, legacy `FRE`/`FLD`/`VEH`/`MED`/`LND` RX aliases) and `AprsRx` drops non-`S247` AX.25 frames, with unit tests.

**Exit Gate:** `rf-gateway` container builds cleanly on Linux, decodes all 4 Android test WAVs accurately, encodes playable Bell 202 AFSK WAVs, enforces the `S247` source filter, and handles human-readable + legacy `[IR]` incident types cleanly.

---

## Phase 2 — Database Schema, PostGIS Migrations & Seed Data (`D1–D3`)
**Goal:** Stand up all 11 normalized PostgreSQL 17 + PostGIS tables via Alembic migrations and seed realistic San Fernando, Bukidnon data.

- [x] Configure SQLAlchemy 2.0 + GeoAlchemy2 + Alembic (`backend/app/db/models.py`, `session.py`, `alembic/`):
  - Tables: `users` (`admin` | `dispatcher`), `barangays` (`MULTIPOLYGON` + `POINT`), `incident_types` (1–24 char immutable `name`, `is_system` protecting the 5 baseline defaults, `is_active`), `responders` (UPPERCASE normalized immutable `call_sign`, `is_registered`, `is_active`), `responder_locations`, `messages`, `message_transmission_attempts`, `advisory_templates`, `incident_reports` (`raw_incident_type_name`, `responder_id`, `assigned_responder_id`, 5 statuses `open`/`verified`/`dispatched`/`resolved`/`dismissed` + `dismissed_at`, `UNIQUE(responder_id, report_code)` + partial `UNIQUE(report_code) WHERE responder_id IS NULL`), `incident_notes`, `system_settings` (`catalog_version`, `beacon_interval_sec`, HQ coords, TX delay; AX.25 source fixed to `S247`).
- [x] Generate clean initial Alembic migration (`0001_initial_schema.py`) with PKs, FKs, unique/check constraints, partial unique index, and GiST spatial indexes.
- [x] Build idempotent `backend/app/db/seed.py`:
  - Loads all **24 official San Fernando barangays** from `backend/data/san-fernando-barangays.geojson` (`ST_Multi(ST_GeomFromGeoJSON(...))` + `ST_Centroid(...)`).
  - Seeds the **5 baseline RF incident types (`is_system = true`)** (`Fire`, `Flood`, `Vehicular Accident`, `Medical`, `Landslide`).
  - Seeds **2 demo accounts** (`admin`, `dispatcher` with Argon2 hashes), **5 registered responders** (UPPERCASE call signs) with beacon tracks, **4 advisory templates**, **15 sample incidents**, sample messages, and default HQ/radio settings (`7.9186, 125.3286`, `tx_delay_ms = 600`, `beacon_interval_sec = 300`, `catalog_version = 1`).

**Exit Gate:** `alembic upgrade head && python -m app.db.seed` succeeds cleanly on a fresh PostGIS container; `ST_Contains` resolves `(7.9186, 125.3286)` to **Halapitan**.

---

## Phase 3 — FastAPI `/api/v1` REST Backend (`B1–B9`, `Q4`)
**Goal:** Implement the complete REST API conforming strictly to ITSD 85 Section 6 standards.

- [x] **Core Infrastructure:**
  - Argon2 password hashing + **Pure JWT Bearer** auth (`access_token` 1h + `refresh_token` 7d) + `require_admin` / `require_auth` dependencies (`B3`, `B4`).
  - Login rate limiting returning `429 Too Many Requests` (`Q4`).
  - Global exception handlers producing unified `{ "error": { "code", "message", "details" } }` JSON (`B1`, `B5`) with zero stack traces on `500`.
  - Shared pagination/filter/sort helper returning `{ "data": [...], "meta": { "page", "limit", "total", "total_pages" } }` (`B6`).
  - Structured request/error logging middleware redacting `Authorization`, tokens, and passwords (`B9`).
  - Strict CORS allowlist, `GET /api/health` (`status`, `version: APP_VERSION`, `database`, `rf_gateway`) (`B8`), and OpenAPI 3 at `/api/docs` (`B7`).
- [ ] **API Routers (`/api/v1/*`):**
  - `auth`: `POST /login`, `POST /refresh`, `GET /me`.
  - `dashboard`: `GET /summary` (KPIs, timelines, type/barangay distributions, RF gateway health).
  - `incident-reports`: Full CRUD (`POST` returns `201 + Location`, `DELETE` is `admin`-only returning `204`), statuses `open`/`dispatched`/`resolved`/`dismissed`, PostGIS `ST_Contains` auto-barangay, `POST /{id}/dispatch` (assign or reassign one responder + `dispatched` immediately + optional APRS `DISPATCH` Quick Message WAV), `GET /{id}/nearest-responders` (PostGIS `ST_Distance` + `busy_report_code`), `GET/POST /{id}/notes`.
  - `responders`: Admin CRUD (`POST`/`PATCH`/`DELETE`; normalizes `call_sign` UPPERCASE trimmed & keeps it immutable on `PATCH`), `GET /{id}/onboarding-qr` (`admin`, identity-only `S247:1` `t: "onboard"`), read-only for `dispatcher`, `GET /{id}/locations`, `GET /tracking`.
  - `messages`: `GET` paginated/filtered, `GET /{id}`, `POST` (modulates AFSK WAV via `rf-gateway`, gracefully queues if `rf-gateway` is offline per `T3`), `POST /{id}/resend`.
  - `advisory-templates`: Full CRUD (`DELETE` is `admin`-only).
  - `rf`: `GET /status`, `POST /audio-ingest` (forwards PCM/WAV to `rf-gateway`, enforces fixed `S247` AX.25 source filter, normalizes call sign UPPERCASE, auto-creates `is_registered=false` responder for unknown call signs, persists packets from `is_active=false` responders normally (no badge), matches incident type names case-insensitively and preserves unlisted names via `raw_incident_type_name` without polluting `incident_types`, deduplicates `[IR]` by `(responder_id, report_code)` and `[QM]`/`[BCN]` echoes within ~15 s, auto-appends Operational Notes on `ACK <RPT_CODE>` quick messages, resolves barangay, persists, broadcasts SSE event), `GET /events` (SSE).
  - `admin` & reference: `users` (Admin full CRUD), `barangays` (Read auth / Admin `PATCH` `name`/`area_km2` only), `incident-types` (Read auth; Admin `POST`/`PATCH` custom 1–24 char immutable names, `is_system` protected, `DELETE` allowed only on unused custom types [`409` used / `422` `is_system`]), `settings` (Read auth / Admin `PATCH` HQ coordinates + `tx_delay_ms`; AX.25 source fixed to `S247`).
- [ ] Export complete OpenAPI 3 spec to `docs/03-api/openapi.yaml` (`B7`).

**Exit Gate:** Every endpoint works in `/api/docs`, follows Section 6 status codes & JSON envelopes, enforces `admin` vs `dispatcher` (`403`), and gracefully handles `rf-gateway` downtime.

---

## Phase 4 — Brand-New Responsive Frontend (`F1–F6`)
**Goal:** Build a crisp, accessible, mobile-first (`360 px` + desktop) React + Vite + Tailwind + Leaflet Command Center SPA with always-on acoustic RF support.

- [ ] **App Shell & Global Services:**
  - Clean Light Operational Command UI (crisp white/slate cards, dark navy collapsible sidebar, high-contrast emergency badges mirroring `../mobile/`'s clean visual style).
  - JWT Auth provider (login, silent refresh, logout, role-based route/menu guards for `admin` vs `dispatcher`).
  - **Always-On Acoustic Mic Bridge** in the global Top Header (`getUserMedia` at `48 kHz` with EC/NS/AGC disabled → streams/chunks to `POST /api/v1/rf/audio-ingest`, live green `RF Listening` indicator + audio meter, auto-mutes during outgoing TX speaker playback + `500 ms` tail, red `RF Gateway Offline` T3 fallback banner) + SSE live refresh listener.
- [ ] **11 Responsive Screens:**
  1. `/login` — Login form with client validation & clear `401`/`429` error messages.
  2. `/` — Operations Dashboard (KPI cards, one incidents-over-time chart, type breakdown, recent incidents).
  3. `/messaging` — Broadcast feed, `175`-char composer, Advisory Template picker, HQ/Pin GPS selector, TX audio player, Resend/Retransmit.
  4. `/map` — Leaflet OpenStreetMap + 24 San Fernando barangay polygons (Incident Markers, Live Responder Tracking & Beacon Trails, Barangay Polygon Heatmap).
  5. `/incidents` — Server-paginated/filtered/sorted table + **CSV and PDF** export + Admin Delete.
  6. `/incidents/:id` — Unverified-RF badge (`T6`), `Unregistered Call Sign` & `Unlisted: <name>` warning badges (reclassify / Admin promote-type), mini-map, PostGIS Nearest Active Responders (`is_active = true`, busy ones labelled `On <RPT_CODE>`), Dispatch/Reassign (with "Also send dispatch over radio" checkbox, default on), **Resolve** and **Dismiss** controls, Operational Notes timeline (including RF `ACK` and reassign auto-notes).
  7. `/incidents/new` & `/incidents/:id/edit` — Validated form (active Incident Types) + Leaflet pin picker + auto barangay preview.
  8. `/responders` & `/responders/:id` — Directory with **`Unregistered Call Sign`** badges, an `Inactive` status chip + beacon trail history; Admin-only `+ Onboard Responder`, printable **Personal Onboarding QR Card** modal (`qrcode.react`), Approve/Edit/Deactivate/Delete.
  9. `/templates` — Advisory Templates CRUD (`≤ 175`-char counter, Admin-only Delete).
  10. `/rf-gateway` — Live `rf-gateway` status & fallback panel (`T3`), mic diagnostics, and WAV file test uploader.
  11. `/admin/users`, `/admin/incident-types`, `/settings` — Admin-only Users CRUD, web-side Incident Types (`is_system` protected + custom 1–24 char names, delete-unused), and HQ settings (fixed `S247` network ID); Dispatcher sees profile info in `/settings`.

**Exit Gate:** Zero console errors, all 11 screens usable at `360 px` width and desktop, role-gated menus/buttons verified for both `admin` and `dispatcher`, and live acoustic audio TX/RX + SSE updates working end-to-end.

---

## Phase 5 — Automated Tests, Linting, Docker Compose & CI/CD Files (`Q1–Q5`, `DP1–DP2`, `DP6`, `D4`)
**Goal:** Lock in quality gates, single-command containerization, reverse proxy, CI/CD workflow, and backup scripts.

- [ ] **Backend Quality (`Q1`, `Q3`):**
  - Configure `ruff` linter (zero warnings).
  - Write comprehensive `pytest` + `httpx` test suite covering every endpoint's success path + failure paths (`401`, `403`, `404`, `409`, `422`, `429`), PostGIS `ST_Contains`/`ST_Distance`, and `rf-gateway` offline fallback; verify **`≥ 60%` backend line coverage** (`pytest --cov=app`).
- [ ] **Frontend Quality (`Q2`, `Q3`):**
  - Configure `eslint` (zero errors).
  - Write Vitest + React Testing Library tests covering **Login** and **main Incident / RBAC workflow**.
  - Verify `npm run build` succeeds cleanly.
- [ ] **Containerization & Reverse Proxy (`DP1`, `DP2`, `DP6`):**
  - `backend/Dockerfile`, `frontend/Dockerfile` (multi-stage Vite → Nginx with SPA fallback).
  - `deploy/Caddyfile` (routes `/api/*` → `api:8000`, `/` → `web:80`, OWASP security headers).
  - Root `compose.yaml` (`db` with `db-data` volume & healthcheck, `rf-gateway`, `api`, `web`, `proxy` exposing only `:8080`, `tunnel`).
- [ ] **CI/CD, Backup Scripts & Docs (`DP4`, `D4`, `D5`):**
  - `.github/workflows/ci-cd.yml` (`backend` lint + pytest+cov against PostGIS service, `frontend` lint + vitest + build, `deploy` on `[self-hosted, linux, deploy]` runner with Alembic migrate + `/api/health` `$GITHUB_SHA` check).
  - `scripts/backup_db.sh` and `scripts/restore_db.sh` (`D4`).
  - `README.md` with every ITSD 85 Section 10.3 required heading (Live URL, API docs, demo accounts, run/test commands, FOSS license credits).

**Exit Gate:** `docker compose up -d --build` brings the entire 6-container stack online cleanly; all linters and tests pass with `≥ 60%` backend coverage.

---

## Phase M — Android Responder App (`mobile/`, wire-compatible with `../radio-web/` codecs)
**Goal:** Rebuild the responder app UI screen by screen from `design/mobile-prototype.html` on top of the radio layer copied from the frozen `../mobile/` (never edited, never deleted). Locked 3-tag wire format (`[BCN]`, `[QM]`, `[IR]`), `S247` source, 48 kHz mono `PCM16`, Bell 202 1200-baud AFSK. Built and tested locally with Gradle (no CI job). Defaults: portrait only, light theme only (dark theme = future item), English, `minSdk 26`, package `com.safer247.mobile`.

**Per-increment rule:** update that screen's HTML in `design/mobile-prototype.html` first, then port to Compose. Developer runs `gradlew.bat :aprs-core:testDebugUnitTest` and `gradlew.bat assembleDebug` from `mobile/`, then the manual emulator checks, and reports the output before a box is ticked.

- [x] **M.0 — Docs only:** PRD §6/§8.1/§9.1, this phase, and `AGENTS.md` §1 updated for `mobile/`.
- [x] **M.1 — Copy + stub:** copy the working tree of `../mobile/` (excluding `.git`, `build/`, `.gradle/`, `.idea/`, `local.properties`, `MainActivity.kt`); stub `MainActivity` shows `RxState`, received count, last sender; `aprs-core` tests pass; `assembleDebug` succeeds.
- [x] **M.2 — M1 type names in `aprs-core`:** `IncidentReport` carries a validated 1–24 char name; legacy `FRE`/`FLD`/`VEH`/`MED`/`LND` aliases kept; RX no longer drops unknown names; TX sends full baseline names; unit tests + WAV round-trip.
- [x] **M.3 — Length limits:** TX enforces `[QM]` ≤ 175 and `[IR]` ≤ 155 printable-ASCII chars via shared constants; unit tests.
- [x] **M.4 — Design system:** `Theme.kt` tokens, bundled Inter (same as the web console) + IBM Plex Mono (SIL OFL), shared components, navigation skeleton, launcher icon.
- [x] **M.5 — M2 Onboarding:** CameraX + ZXing scan of `S247:1` (ZXing is a classical decoder, chosen over ML Kit because `AGENTS.md` §3 forbids ML models); manual call-sign fallback (a visible outlined "No card? Enter call sign" button, not a hidden link); DataStore identity; hardcoded `Alpha-1` removed; re-scan never wipes messages. JVM tests: `CallSignTest`, `OnboardingQrTest`. Screens redesigned from the Design canvas (2026-12): scan, wrong-QR, camera-off, manual entry, "You're set up", and the Setup screen (identity card, re-scan, Microphone and Notifications permissions).
- [x] **M.6 — Persistence + Feed + Report Detail:** Room 2.8.5 (KSP) stores received SAFER 247 quick messages and reports (newest 500; beacons, photo brackets and non-SAFER APRS are ignored); Channel feed with `ALL` / `REPORTS`, real status strip and a "Microphone is off" banner; grey badge for unlisted types; Report Detail (type, description, sender, time, coordinates, report ID, copy coordinates); feed rows show `sender · report ID` instead of the prototype's place name / PHOTO (the phone is offline and photos are out of scope); `S247` shown as Command Center; `CHANNEL BUSY · RECEIVING` in the status strip; new messages highlighted for 3 s and an "N new messages" pill when scrolled away. JVM tests: `MessageMappingTest`, `FormattingTest`.
- [x] **M.7 — M4 Dispatch card + ACK:** pinned Dispatch card (Design canvas option C: one-line red banner with a one-tap **EN ROUTE** button, tap the row for the full card) for the newest `[QM|S247]DISPATCH <MY_CALL>:` message, on every tab; `EN ROUTE` sends the ordinary quick message `ACK <RPT_CODE> En route` with the phone's last known position (no wire change); the card shows sending / sent / failed (derived from the own message, no new database column); `DISMISS` is remembered (`DispatchStateStore`) and a newer dispatch pins again; a dispatch with no report code offers `REPLY ON CHANNEL` instead; `S247` shown as **Command Center** (done in M.6). The dispatch notification stays M.13. JVM tests: `DispatchParserTest`.
- [x] **M.8 — Quick Message + sending:** composer with 175-char counter and "about N s on the air" from the real encoder (`QuickMessageDraft`); ASCII only (emoji, accents and curly quotes are dropped as typed, with a note); position attached as an APRS position packet (fresh GPS fix, else Android's last known, else our saved last fix up to 24 h old, else the text-only `:ALL` fallback) via `LocationProvider`/`FixStore`, packet carries the fix's own time, age shown in the composer (amber `OLD` after 15 min); if the channel is busy when SEND is pressed, warn "Channel busy. Wait, or send anyway." (never block the send); **no separate Sending screen**: SEND returns to the Feed where the own row (`YOU`) shows `SENDING…` → `SENT` / `FAILED` (Room DB v2 with a 1→2 migration), plus a one-line failure banner. Setup gets the **Location** row. JVM tests: `QuickMessageDraftTest`, `PositionFixTest`.
- [x] **M.9 — M3 New Report:** step 1 = six full-width bands that share the screen height equally (Design canvas option A: type-colour stripe, icon, name, radio; the chosen band turns dark with a check) for the 5 baseline types + `Other` (which asks for a 1–24 char name; a name that is a baseline type in any letter case or a legacy code is sent as that baseline), step 2 = description ≤ 155 (printable ASCII, shared cleaning rule with Quick Message), facts card FROM / POSITION / REPORT ID (real `AprsTx.generateReportId()`, made before sending so it can be quoted by voice), `SEND REPORT` returns to the Feed where the own report row (type-colour bar, `YOU`, `SENDING…`/`SENT`/`FAILED`) is saved like any message (no schema change). Position comes from `LocationProvider` through the shared `rememberPositionState`; a missing position or busy channel warns but never blocks. The `microphone|location` service type is **not** part of M.9 (position is read only while the app is open); it moves to M.10. JVM tests: `ReportDraftTest`.
- [x] **M.10 — M5 Beacon:** Beacon tab (Design canvas option 2, status card): `BEACON MY POSITION NOW` (one shot) or `START REPEATING · N MIN` (15/30/60; first beacon at once, then every 5 min, so 3/6/12 beacons, then auto-off). While repeating the card counts down the time left and the next beacon, a tally shows `sent / skipped / failed`, and `STOP REPEATING` ends it; the one-shot stays available as an extra. A beacon needs a position no older than 15 min, otherwise that attempt is skipped and the screen says so (never sent late; repeating tries again next round and never stops itself). A scheduled beacon waits for a quiet channel (retry every 5 s, send anyway after 30 s). Nothing is saved: swipe-away or restart means OFF, and beacons are not Feed rows. State is also shown on the Feed strip (`BEACON ON · N MIN`) and in the ongoing notification with a `STOP BEACON` action. Adds the `microphone|location` foreground-service type (`FOREGROUND_SERVICE_LOCATION`, declared only when location permission is granted) so position can be read with the screen off. Pure rules in `BeaconSchedule`, process-wide `BeaconScheduler`; JVM tests: `BeaconScheduleTest`.
- [x] **M.11 — M6 Retransmit:** (Design canvas direction A) your own quick-message rows in the Feed open **Your message** (status `SENT` / `NOT SENT` / `SENDING…`, the text, FROM / SENT / ATTEMPTS / POSITION, and a big `RETRANSMIT`); your own reports keep opening Report Detail, which gains the same ATTEMPTS row and button. Own rows show a `›`. A retransmit **reuses the same row** (back to SENDING, new time, `attempts + 1`, row moves to the top; Room v2 → v3, `MIGRATION_2_3`) and sends the **same text and stored position** (a report keeps its report ID, so HQ treats it as the same incident). After a send that went out the button waits (`RETRANSMIT IN N S`, 15 s echo window plus about 5 s of airtime) because HQ drops an identical `[QM]` that comes too soon; a failed send never waits. A busy channel shows the usual `WAIT` / `SEND ANYWAY` warning. The screen stays open and shows the result (a `Sending…` toast). Wording never claims delivery. Left out: "Edit and resend". JVM tests: `RetransmitTest`.
- [x] **M.12 — Find:** (prototype S9) the Feed's `FIND` opens one screen with a search box, `TYPE` chips (Fire, Flood, Vehicular Accident, Medical, Landslide, Other; several can be chosen, and choosing any shows reports of those types only) and `WHEN` (Any time, Today, 7 days = today and the 6 days before, Pick = one day from a date picker). The search is case-insensitive over the message text, the sender (call sign, or "Command Center" for HQ), the report type and the report ID. The big button counts the matches before you commit (`SHOW 3 MESSAGES`, `SHOW ALL 47 MESSAGES`, or a disabled `NO MATCHES`) and returns to the Feed, which shows only the matches under a `FILTERED · N MATCHES · CLEAR` bar; ALL / REPORTS still apply on top, the pinned Dispatch card is never filtered out, and an empty result says "No messages match". The filter lives in memory (kept over rotation, gone after a restart). The 500 stored rows are filtered in memory: no schema change, no database query, no new library. JVM tests: `FindFilterTest`. (The Setup screen — call sign, re-scan, permissions — was built in M.5.)
- [ ] **M.13 — Lock-screen notification** polish: only what the Feed shows notifies (quick messages and reports from others); a dispatch to this phone gets its own alert with an `EN ROUTE` button; reports open Report Detail; alerts are stacked and cleared when the app opens; vibrate only, never a sound (radio VOX); the always-on row reads "Listening on channel" with the call sign (prototype S12).
- [ ] **M.14 — Wrap-up:** README license credits (javAX25 GPL-2.0-or-later, ZXing and CameraX Apache-2.0, Room, DataStore, navigation-compose, Inter and IBM Plex Mono SIL OFL); Phase 6 checklist updated.

**Exit Gate:** `aprs-core` tests pass; app installs and every PRD §8.1 screen works on the emulator; WAV round-trip decodes `[BCN]`, `[QM]`, `[IR]`.

---

## Phase 6 — Your DevOps Deployment, Acoustic Demo Test & `v1.0` Release (`DP3–DP5`)
**Goal:** Bring the system live on your Ubuntu VM + Cloudflare Tunnel, verify CI/CD & acoustic phone demo, and tag `v1.0` by **December 1**.

- [ ] **GitHub Setup (`DP5`):** Create `itsd85-final-<section>-<teamname>`, push project via feature branch/PR, enable `main` branch ruleset (PR required, `backend` and `frontend` checks required, force pushes blocked), and add instructor as collaborator if private.
- [ ] **Ubuntu VM & Cloudflare Tunnel (`DP3`, `DP4`, `Q5`):**
  - Install Docker Compose + GitHub Actions self-hosted runner (`[self-hosted, linux, deploy]`) on your Windows laptop's Ubuntu VM.
  - Create `/home/deploy/secrets/finalproject.env` (`chmod 600`) with real DB password, JWT secret, `APP_ALLOWED_ORIGINS`, and named Cloudflare `TUNNEL_TOKEN` pointing to `http://proxy:80`.
  - Disable Windows sleep while plugged in during evaluation week.
- [ ] **Verify Auto-Deploy (`DP4`):** Merge a PR into `main` → confirm green CI/CD run and `GET https://<your-domain>/api/health` returns the new commit SHA + `database: connected` + `rf_gateway: connected`.
- [ ] **Test Backup & Restore (`D4`):** Run `scripts/backup_db.sh` and test `scripts/restore_db.sh` once; record date, filename, and row counts verified.
- [ ] **Live Defense Rehearsal:**
  - Put Android phone (`mobile/`) in **Airplane Mode**, test acoustic `[IR]`, `[BCN]`, and `[QM]` RX/TX against `https://<your-domain>`.
  - Re-check the live Direwolf decode rate with the `AudioTrack` tail fix (`playbackMarginMs = 250`, `TX_TAIL_UNITS = 5`, head-position wait) carried over from the old app; target ~95–100 %.
  - Run `docker compose stop rf-gateway` to verify the red **T3 graceful fallback banner** and safe message queueing, then `docker compose start rf-gateway`.
  - Verify `admin` vs `dispatcher` login, `403` check, and `/api/docs`.
- [ ] **Freeze Release:** Tag `v1.0`, publish GitHub Release with live URL & demo accounts, and submit on Google Classroom.
