# AGENTS.md — AI Agent Development Guidelines for SAFER 247 (ITSD 85 Edition)

This file governs all AI coding agents working inside `itsd85/`. Read this file, [PRD.md](./PRD.md), and [notes/BUILD_PHASES.md](./notes/BUILD_PHASES.md) before making any changes.

---

## 1. Sources of Truth & Repository Boundaries

- **Primary Specs:** Always follow [PRD.md](./PRD.md) (locked scope, roles, schema, API contract, UI screens) and [notes/BUILD_PHASES.md](./notes/BUILD_PHASES.md) (ordered build sequence & exit gates).
- **Strict Code Provenance:**
  - **NEVER** read from, copy, or reuse code/UI from `../web/`.
  - Reuse **only** the verified Python APRS codecs from `../radio-web/backend/radio/` (`protocol.py`, `aprs_rx.py`, `codecs/*`).
  - **Mobile app (`mobile/`):** the Android app lives in `itsd85/mobile/`. Its radio layer (`aprs-core`, `radio/`, `RadioViewModel`) is copied **once** from the earlier `../mobile/` project, which stays frozen: **NEVER** edit or delete `../mobile/`, and never copy its `MainActivity.kt` UI. All later mobile changes happen only in `itsd85/mobile/`. Commands that touch `mobile/` (Gradle, `adb`, copy) are developer-executed per §2.3.
  - **NEVER** break wire-protocol compatibility between `mobile/` and the backend (locked 3-tag wire format `[BCN]`, `[QM]`, `[IR]`, fixed `S247` AX.25 network source filter, 48 kHz mono `PCM16`, Bell 202 1200-baud AFSK, `≤ 175`-char `[QM]` / `≤ 155`-char `[IR]` body, 1–24 char `<TYPE_NAME>` with legacy `FRE`/`FLD`/`VEH`/`MED`/`LND` RX aliases).

---

## 2. Incremental Build & Mandatory "Teach-Back" Workflow

The developer must understand every component of the system (including for live defense Q&A). Agents **must** follow this rhythm:

1. **Build one small, logical increment at a time** within the active phase in [notes/BUILD_PHASES.md](./notes/BUILD_PHASES.md). Never silently dump an entire multi-layer phase in one giant unreviewed batch.
2. **After every increment, provide a clear, plain-English explanation covering:**
   - **What was built:** Files created or modified and what each one does.
   - **How it fits the current Build Phase:** Which checklist item/milestone in `BUILD_PHASES.md` it completes and what comes next.
   - **How it connects to the overall system:** How this piece interacts with the rest of SAFER 247 (Android mobile app, `rf-gateway`, FastAPI, PostGIS, React UI, or Caddy/Docker) and which ITSD 85 requirements (`F`, `B`, `D`, `Q`, `DP`, `T`) it satisfies.
3. **Developer-Executed Commands (Hands-On Defense Readiness):** Whenever an increment requires running setup, dependency install, build, lint, test, database migration/seed, Docker Compose, backup/restore, or Git commands (e.g., `python -m venv`, `pip install`, `npm install`, `ruff`, `pytest`, `eslint`, `vitest`, `alembic`, `docker compose`, `scripts/backup_db.sh`, `git ...`), **the developer must run them directly** so they know every command by heart and can demonstrate them live during defense. Agents must **NOT** run these commands on the developer's behalf unless explicitly asked to in that turn. Instead, agents must provide:
   - The **exact command(s)** to run (and working directory).
   - A **plain-English explanation** of what each command and flag does.
   - What the **expected output** looks like, waiting for the developer to run it and share the result before marking the step verified.
   - *(Strictly read-only filesystem/codebase inspection remains allowed so agents can research facts without interrupting the developer.)*
4. **Pause for user confirmation** before advancing to the next increment (unless the user explicitly asks to batch specific steps).

---

## 3. Hard Scope Guardrails (Do NOT Add)

Do **not** invent or re-introduce features excluded from [PRD.md](./PRD.md):
- **NO** SSTV / PD90 image encoding, decoding, or pairing.
- **NO** OpenCV or image enhancement features.
- **NO** AI / ML / LLM models (enabling technologies are strictly **APRS RF Signal Processing** and **PostGIS GIS**).
- **NO** `viewer` role and **NO** public (no-login) map.
- **NO** `rf_telemetry_logs` table or T4 traceability logging.
- **NO** overdue/stale responder beacon alert engine.
- **Protect the 5 baseline `is_system = true` RF Incident Types (`Fire`, `Flood`, `Vehicular Accident`, `Medical`, `Landslide`) from deletion/deactivation.** Admin may Create/Edit (description, color) custom 1–24 char immutable names (**NO** soft-deactivation) (hard-delete allowed ONLY on unused `is_system = false` types; **NO** `name` mutation). Mobile ships the 5 fixed baseline types + `Other` (free text); incoming type names are matched case-insensitively against `incident_types.name` (plus legacy 3-char RX aliases), with no-drop RF decoding, and unmatched names are flagged `Unlisted: <name>` without ever being auto-added to `incident_types`.
- **NO** new RF wire tags (`[CFG]`, `[DSP]`, `[ACK]`, `[ID]`) and **NO** mobile HTTP/online sync, Roster Sync QR, or Shared Catalog Sync QR / `catalog_version` in `v1.0` (mobile onboarding stays 100% offline via the identity-only Personal Onboarding QR; AX.25 source stays fixed to `S247`).
- **NO** `verified` incident status (`open → dispatched → resolved | dismissed`), **NO** multi-responder assignment, **NO** `Inactive Responder` badge, **NO** XLSX export, **NO** photo attachments, and **NO** barangay create/delete or polygon editing (see PRD §2.2 and §4.0).

---

## 4. Technical & ITSD 85 Compliance Standards

### Backend REST API (`backend/`)
- **Conventions (`B1`, `B5`, `B6`):** Base path `/api/v1/*`, plural hyphenated resource names, `201 Created` + `Location` header on create, `204 No Content` on delete, ISO 8601 UTC timestamps.
- **Unified Error Format:** Every error (`400`, `401`, `403`, `404`, `409`, `422`, `429`, `500`) must return `{ "error": { "code", "message", "details" } }` with zero stack traces leaked on `500`.
- **List Envelope:** All list endpoints support `?page=&limit=&sort=&q=` plus resource filters and return `{ "data": [...], "meta": { "page", "limit", "total", "total_pages" } }`.
- **Auth & RBAC (`B3`, `B4`, `Q4`):** Argon2 password hashing + Pure JWT Bearer tokens (`access_token` 1h, `refresh_token` 7d), admin-only user creation (no public `/register`), login rate limiting (`429`), strict server-side `admin` vs `dispatcher` enforcement on every protected endpoint.
- **Docs & Health (`B7`, `B8`, `B9`):** OpenAPI 3 Swagger UI served at `/api/docs` (and exported to `docs/03-api/openapi.yaml`); `GET /api/health` returning `{ status, version: APP_VERSION, database, rf_gateway }`; request/error logging that redacts `Authorization`, passwords, and tokens.

### Database (`D1–D4`)
- PostgreSQL 17 + PostGIS (`postgis/postgis:17-3.5-alpine`), 11 normalized tables per [PRD.md](./PRD.md) §6.
- All schema changes **must** go through Alembic migrations—never manual ad-hoc SQL edits.
- Barangay seed loads all 24 official San Fernando, Bukidnon polygons from `backend/data/san-fernando-barangays.geojson`.

### RF Gateway (`rf-gateway/`)
- Runs in its own Docker container (`T3`) using Linux Direwolf + pure-software 48 kHz mono `PCM16` / WAV HTTP bridge (no host sound-card driver required inside Docker).
- Never exposed outside the Docker network (`T2`, `DP2`).
- Backend & UI must degrade gracefully with a clear offline banner and safe `queued` message persistence when `rf-gateway` is stopped (`T3`).

### Frontend (`frontend/`)
- React + Vite + Tailwind CSS + Leaflet (OpenStreetMap) + Recharts + `qrcode.react` + SheetJS (`xlsx`) + jsPDF.
- **Clean Light Operational Command UI** (crisp white/slate surfaces, dark navy collapsible sidebar, high-contrast emergency badges echoing `../mobile/`'s clean visual language).
- Responsive down to **`360 px`** phone width (`F4`), accessible `<label>`s, keyboard navigation, and WCAG AA contrast (`F6`).
- Role-gated menus/actions (`F5`) strictly matching `admin` vs `dispatcher`.
- Global **Always-On Acoustic Mic Bridge** in the top header bar (raw 48 kHz PCM with EC/NS/AGC disabled → `/api/v1/rf/audio-ingest`, live status indicator, auto-mute + `500 ms` tail during TX playback).

---

## 5. Git Ownership, Security & Verification Rules

- **User-Only Git Commits & Pushes:**
  - Agents must **NEVER** run `git commit`, `git push`, `git tag`, or open/merge Pull Requests.
  - The user handles all commits, pushes, branches, and PRs under their own GitHub account.
  - At the end of each increment, agents may suggest a clear, meaningful commit message and branch/issue note (`Closes #N`) for the user to use.
- **Secrets & Privacy (`Q4`, `Q5`):**
  - Never hard-code credentials, tokens, or secrets; never create or commit real `.env` values into tracked files.
  - Always keep `.env.example` updated with dummy values whenever an environment variable is added.
- **Verification & Honesty (`Q1–Q3`, §13):**
  - Provide the exact relevant verification commands (`ruff`, `pytest`, `eslint`, `vitest`, `npm run build`, etc.) for the developer to run after each code increment, wait for their actual command outputs, and never fabricate test results or coverage percentages.
  - Credit any newly introduced open-source library with its license for `README.md` and documentation.
  - Update checkboxes in [notes/BUILD_PHASES.md](./notes/BUILD_PHASES.md) only after the developer confirms the increment's verification output passed.
