# SAFER 247 — 48-Hour App-First Defense Sprint Plan (Defense: Dec 3, 2026)

> **Created:** 2026-12-01  
> **Defense Date:** December 3, 2026 (~48 hours)  
> **Status:** ✅ Approved — Active Sprint Plan  
> **Goal:** Deliver a polished, reliable, end-to-end **Command Center ↔ Android Mobile App** workflow first, while protecting the highest-weight ITSD 85 rubric criteria and deferring full Docker/Cloudflare packaging until the app is working.

---

## 1. Hard Cuts & Smart Shortcuts for 48 Hours

### What We CUT Right Now
- **Ubuntu VM + GitHub Actions self-hosted auto-deploy runner:** Run Docker Compose + Cloudflare Tunnel directly on **Windows Docker Desktop** on Dec 2 night (zero VM networking or Linux runner setup).
- **Optional `architecture-review.md` refactors (`H2` listener lease, `M2` Direwolf watchdog):** `H1` (event-loop blocking fix) is already done and verified! During defense, simply run **one** dispatcher browser tab with the mic enabled.
- **Interactive GeoJSON polygon drawing UI on `/admin/barangays`:** All 24 official San Fernando polygons load automatically from `backend/data/san-fernando-barangays.geojson`. Keep `/admin/barangays` as a clean table + Create/Edit/Delete form (with an optional GeoJSON text box).

### What We KEEP (Saves Time AND Protects Big Rubric Points)
- **Keep `db` (PostGIS) + `rf-gateway` in Docker locally (`compose.dev.yaml`):** `rf-gateway` is already built and verified, and PostGIS in Docker takes 1 command vs. manual Windows install.
- **Develop FastAPI + React natively on Windows** (`uvicorn --reload` + `npm run dev`) for instant hot-reload during Dec 1–2.
- **Bake in `H3`, `M1`, `M3` natively as we code** (0 extra time):
  - `H3`: sequential 500 ms chunk queue in the React Always-On Mic Bridge.
  - `M1`: `@microsoft/fetch-event-source` + 15 s SSE heartbeat.
  - `M3`: DB `is_active` + live `role` check in `get_current_user`.
- **Synchronous SQLAlchemy 2.0 (`psycopg` v3) + FastAPI `def` endpoints** (faster to write, zero async ORM bugs, easy to explain in defense Q&A).
- **Wrap into `compose.yaml` + Caddy + Cloudflare Tunnel on Dec 2 night (~1.5 hrs)** so you still present from a real **public HTTPS URL** (protecting Criterion 7 and avoiding the §12.4 unreachable-URL cap).

---

## 2. Development Architecture (Blocks 1–8)

```text
📱 Android App (Airplane Mode — Offline RF Acoustic Audio)
      │  ▲  48 kHz Bell 202 AFSK Audio (through air)
      ▼  │
💻 Chrome on Windows (React Vite :5173 — Always-On Mic/Speaker Bridge)
      │  ▲  /api/* Vite dev proxy
      ▼  │
🐍 FastAPI on Windows (uvicorn --reload :8000)
      ├──▶ 🐘 Docker: PostGIS (:5432, db-data volume)
      └──▶ 📻 Docker: rf-gateway (:8100, Linux Direwolf — ALREADY DONE)
```

---

## 3. Hour-by-Hour Execution Schedule (Dec 1 → Dec 3)

### Day 1 — Dec 1 (Afternoon & Evening): Complete Database + FastAPI Backend

- [ ] **Block 1 (Phase 2 — ~1.5 hrs): PostGIS Database, 11 Models, Alembic & Seed**
  - `compose.dev.yaml` (`db` PostGIS + `rf-gateway`), `backend/pyproject.toml` deps, SQLAlchemy 2.0 + GeoAlchemy2 11 models, Alembic `0001_initial_schema.py`, idempotent `seed.py` (24 San Fernando barangays, 5 incident types, `admin`/`dispatcher`, 5 responders, 4 templates, 15 incidents, HQ settings).
  - **Exit Gate:** `docker compose -f compose.dev.yaml up -d`, `alembic upgrade head`, `python -m app.db.seed`, and `ST_Contains(7.9186, 125.3286)` = **Halapitan**.

- [ ] **Block 2 (Phase 3A — ~1.5 hrs): FastAPI Core + Auth/RBAC + Admin/Reference APIs**
  - FastAPI app wiring, settings, unified `{ error }` exception handlers, `{ data, meta }` pagination helper, redacted request logging, CORS, `GET /api/health`, Argon2 + Pure JWT Bearer auth (`/login`, `/refresh`, `/me`), login rate limit (`429`), DB-backed `is_active`/role RBAC (`require_auth`, `require_admin`), plus `users`, `barangays`, `incident-types`, `settings` routers.
  - **Exit Gate:** Login as `admin` & `dispatcher` in `/api/docs`; `dispatcher` gets `403` on `/api/v1/users`; `/api/health` shows `database: connected` & `rf_gateway: connected`.

- [ ] **Block 3 (Phase 3B — ~2 hrs): RF Ingest, Messages TX & SSE (Heart of System)**
  - `rf-gateway` HTTP client with graceful T3 offline handling, `POST /api/v1/rf/audio-ingest` (decode → `AprsRx` → auto-create `is_registered=false` responder → PostGIS `ST_Contains` → persist Beacon/QM/IR → SSE broadcast), `GET /api/v1/rf/status`, `GET /api/v1/rf/events` (SSE + 15 s heartbeat), `messages` (`GET`, `POST` → `aprs_tx.py` → `rf-gateway /encode-afsk` → WAV or `queued` fallback, `POST /{id}/resend`).
  - **Exit Gate:** Upload `ir_gps.wav`, `bcn_gps.wav`, `qm_gps.wav` via `/api/docs` → real PostGIS rows created! Stop `rf-gateway` → `POST /api/v1/messages` saves safely as `queued` without crashing.

- [ ] **Block 4 (Phase 3C — ~2 hrs): Incidents, Dispatch, PostGIS Nearest Responders & Dashboard**
  - `incident-reports` CRUD + `ST_Contains`, `POST /{id}/dispatch` (assign responder + `dispatched` + optional APRS WAV), `GET /{id}/nearest-responders` (`ST_Distance`), `notes`, `responders` CRUD + `/tracking` + `/locations`, `advisory-templates` CRUD, `dashboard/summary`.
  - **Exit Gate:** Full Swagger check of every endpoint; `nearest-responders` ranks seeded responders by distance in meters.

---

### Day 2 — Dec 2 (Morning & Afternoon): Polished React UI + Live Phone Test

- [ ] **Block 5 (Phase 4A — ~2 hrs): React App Shell + Auth + Global Always-On Mic Bridge + SSE**
  - Vite + React + Tailwind scaffold (`/api` proxy to `:8000`), JWT Auth context (login, silent refresh, role guards), Clean Light Operational Command Shell (dark navy collapsible sidebar, `360 px` mobile drawer), **Global Always-On Acoustic Mic Bridge** (48 kHz raw PCM, EC/NS/AGC off, sequential 500 ms queue, live RMS bar, auto-mute + 500 ms tail during TX playback, red `RF Gateway Offline` T3 banner), SSE live refresh provider, `/login` screen.
  - **Exit Gate:** Login works for `admin` & `dispatcher` (Admin nav hidden for `dispatcher`), header shows green `RF Listening` with moving RMS bar, stopping `rf-gateway` shows red offline banner.

- [ ] **Block 6 (Phase 4B — ~3 hrs): High-Impact Operational Screens**
  - `/` **Operations Dashboard** (KPIs + Recharts charts + recent incidents).
  - `/messaging` **APRS Broadcast Messaging** (live feed, 175-char counter, template picker, HQ/Pin GPS, speaker playback, Resend).
  - `/map` **Live Map View** (OpenStreetMap + 24 San Fernando barangay polygons + 3 modes: Incident Markers, Responder Tracking & Trails, Barangay Heatmap).
  - **Exit Gate:** All 3 screens render cleanly on desktop and `360 px` phone width with zero console errors; sending a Quick Message plays audible Bell 202 AFSK audio out of laptop speakers.

- [ ] **Block 7 (Phase 4C — ~3 hrs): Incidents, Responders, RF Test & Admin Screens**
  - `/incidents` (paginated/filtered/sorted table + **CSV/XLSX/PDF export** + Admin delete).
  - `/incidents/:id` (Unverified-RF badge, mini-map, PostGIS Nearest Active Responders, Simple Dispatch + APRS checkbox, status transitions, notes).
  - `/incidents/new` & `/incidents/:id/edit` (map pin picker + live barangay lookup).
  - `/responders` & `/responders/:id` (amber `Unregistered Call Sign` badge, trail history, Admin Onboarding Card modal).
  - `/templates`, `/rf-gateway` (health, mic diagnostics, **WAV test uploader**), `/admin/users`, `/admin/barangays`, `/settings`.
  - **Exit Gate:** Full click-through of all 11 screens as both `admin` and `dispatcher`.

- [ ] **Block 8 (~2 hrs): LIVE Android Airplane-Mode Acoustic Test & Polish**
  - Put Android phone in **Airplane Mode**, send `[IR]`, `[BCN]`, `[QM]` → watch them decode live into Dashboard/Map/Incidents/Messaging → dispatch & broadcast back → confirm Android phone decodes laptop speaker audio! Tune mic gain / speaker volume / UX rough edges.
  - **Exit Gate:** Reliable 2-way acoustic packet exchange between phone and laptop + working WAV uploader backup.

---

### Day 2 Night — Dec 2 Evening: Tests, Docker Packaging, Public HTTPS & Rehearsal

- [ ] **Block 9 (~2 hrs): Automated Tests, Linting & OpenAPI Export**
  - Backend `pytest` + `httpx` (every endpoint success + failure `401`/`403`/`404`/`422`/`429`, PostGIS, `rf-gateway` offline fallback, target `≥ 60%` cov), Frontend `vitest` (Login + Incidents/RBAC), `ruff` + `eslint` clean, export `docs/03-api/openapi.yaml`.
  - **Exit Gate:** `pytest --cov=app`, `npm test`, `npm run build`, `ruff`, `eslint` all green.

- [ ] **Block 10 (~1.5 hrs): One-Command Docker + Public HTTPS (Windows Docker Desktop)**
  - `backend/Dockerfile`, `frontend/Dockerfile` (Vite → Nginx), `deploy/Caddyfile` (OWASP headers + `/api/*` → `api:8000`, `/` → `web:80`), root `compose.yaml` + `cloudflared` tunnel on Windows Docker Desktop (zero VM!), `scripts/backup_db.sh` & `restore_db.sh`, `README.md`.
  - **Exit Gate:** `docker compose up -d --build` runs the whole stack; public `https://...` URL loads and passes full workflow; `docker compose stop rf-gateway` shows T3 banner; 1 backup/restore test recorded.

- [ ] **Block 11 (~1.5 hrs): Defense Rehearsal & Backup Video**
  - Full 15-min defense run-through on the public HTTPS URL + **record a 5-min backup demo video** (in case venue Wi-Fi or room noise acts up).
  - **Exit Gate:** Backup video saved, demo accounts & live URL confirmed, Windows sleep disabled.

---

## 4. Rubric Risk Trade-Off (Consciously Accepted)

| Piece | Status | Risk |
| --- | --- | --- |
| Core App + Mobile RF + PostGIS (`F`, `B`, `D`, `T`, Demo) | **Priority 1 (Blocks 1–8)** | Protected (~55–60+ team pts + 40% individual Q&A) |
| Tests + Lint (`Q1–Q3`) | **Block 9** | Protected (10 pts) |
| `compose.yaml` + Caddy + Public HTTPS (`DP1–DP3`, `DP6`) | **Block 10** | Protected (bulk of Criterion 7 + avoids §12.4 URL cap) |
| Ubuntu VM + GitHub Self-Hosted Auto-Deploy Runner (`DP4` auto-deploy) | **Cut / Bonus only** | Low (~3–5 pts inside Criterion 7 if checked offline) |
