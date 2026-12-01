# SAFER 247 (ITSD 85 Edition) — Product Requirements Document (PRD)

> **Project Title:** SAFER 247: An APRS Radio-Frequency Emergency Messaging and PostGIS Command Center System  
> **Course:** ITSD 85 — Special Topics in Software Development (AY 2026–2027, First Semester)  
> **Instructor:** Rinante M. Buntod  
> **Target Organization:** Local Disaster Risk Reduction and Management Office (LDRRMO), San Fernando, Bukidnon  
> **Workspace Root:** `c:\Projects\capstone2026\safer247\itsd85\`  
> **Target Completion:** December 1, 2026  
> **Status:** Locked Specification — Ready for Implementation

---

## 1. Executive Summary & System Purpose

SAFER 247 enables emergency communication and geographic situational awareness for **LDRRMO San Fernando, Bukidnon** when cellular networks and internet connectivity fail in disaster-affected barangays.

The system reconciles **offline RF field communication** with **modern web deployment & CI/CD** through two distinct layers:

1. **Field-to-Command Layer (100% Offline RF / Acoustic Audio):** Field responders use the existing Android mobile application (`../mobile/`) in offline/Airplane Mode to transmit and receive **Bell 202 1200-baud AFSK / AX.25 / APRS** audio packets (`[BCN]` Location Beacons, `[QM]` Quick Messages, `[IR]` Incident Reports) over VHF/UHF radio or acoustic coupling.
2. **Command Center Web Platform (Public HTTPS Docker Stack):** Built cleanly from scratch inside `itsd85/` (reusing only the verified Python APRS codecs from `../radio-web/backend/radio/` and disregarding `../web/`). Runs via a single `docker compose up -d` on a self-hosted Ubuntu VM inside the team's Windows laptop, exposed at a stable public HTTPS address via **Caddy + Cloudflare Tunnel**, and continuously delivered via **GitHub Actions**.

---

## 2. Locked Scope & Explicit Exclusions

### 2.1 Included in MVP (ITSD 85 Release `v1.0`)
- **APRS RF Messaging & Location Beaconing** via a containerized **Linux Direwolf (`rf-gateway`)** service + always-on browser Acoustic Mic/Speaker Bridge (`48 kHz` mono `PCM16`).
- **PostGIS Geospatial Intelligence** backed by the **24 official PSGC San Fernando, Bukidnon barangay polygons** (`san-fernando-barangays.geojson`):
  - Automatic barangay resolution (`ST_Contains`) on incoming/manual incidents and responder beacons.
  - Nearest active responder ranking (`ST_Distance`) on incident details.
  - Interactive Leaflet OpenStreetMap visualization (Incident Markers, Live Responder Tracking & Breadcrumb Trails, Barangay Polygon Heatmap).
- **2 Web Roles (`admin`, `dispatcher`) + 1 Mobile Role (`responder`)** with strict server-enforced RBAC (`B4`) and role-based UI (`F5`).
- **Full Incident Lifecycle & Simple Dispatch** (`open → verified → dispatched → resolved` | `dismissed`), operational notes, CSV/XLSX/PDF exports.
- **Field Responder Onboarding & Registry** (Admin-managed onboarding with printable **100% Offline Self-Contained Personal Onboarding QR** (`S247:1`), UPPERCASE normalized immutable call signs, automatic flagging of **Unregistered** and **Inactive** RF call signs, and call-sign-keyed peer auto-discovery on mobile).
- **Two-Way APRS Broadcast Messaging & Advisory Templates** (`≤ 175` char `[QM]` / `≤ 155` char `[IR]` AX.25 budget, fixed `S247` AX.25 network source filter, HQ or Map Pin GPS, Resend/Retransmit, plus convention-based closed-loop `DISPATCH <CALL_SIGN>:` mobile alert & 1-tap `ACK <RPT_CODE>` reply).
- **Barangay, Incident Type & User Administration** (Admin-only CRUD). **Incident Types** use human-readable **1–24 char immutable names** directly on the RF wire (protecting the **5 baseline `is_system = true` defaults**: `Fire`, `Flood`, `Vehicular Accident`, `Medical`, `Landslide`), allowing `admin` to Create/Edit/Soft-Deactivate custom types (and hard-delete only unused custom types), distributed offline via a **Shared Catalog Sync QR** (`S247:1`), with mobile **`Other (Custom)`** support and no-drop RF decoding (including legacy `FRE`/`FLD`/`VEH`/`MED`/`LND` RX aliases).
- **RF Gateway Graceful Fallback (`T3`):** Clear offline banner and safe message queueing if `rf-gateway` is unavailable.
- **Full ITSD 85 DevOps & Quality Baseline:** REST `/api/v1/*`, OpenAPI 3 (`/api/docs` + `docs/03-api/openapi.yaml`), `GET /api/health`, Argon2 + JWT Bearer auth, login rate limiting, automated backend (`≥ 60%` coverage) & frontend tests, linting, Caddy reverse proxy, Cloudflare Tunnel, GitHub Actions CI/CD, and DB backup/restore procedure.

### 2.2 Explicitly Out of Scope (Deferred / Excluded)
- **No SSTV / PD90 image transmission or decoding.**
- **No OpenCV / image enhancement pipeline.**
- **No AI / ML / LLM models** (enabling technologies are strictly **APRS RF Signal Processing** and **PostGIS GIS**).
- **No `viewer` role and no public (no-login) map.**
- **No overdue/stale responder beacon alerting engine.**
- **No new RF wire tags (`[CFG]`, `[DSP]`, `[ACK]`, `[ID]`) and no breaking changes to the 3-tag wire structure (`[BCN]`, `[QM]`, `[IR]`)** — `[IR]` carries a 1–24 char human-readable `<TYPE_NAME>` (`≤ 155`-char `[IR]` description, `≤ 253 / 256` bytes worst-case; `[QM]` stays `≤ 175` chars) with built-in RX aliases for legacy 3-char codes (`FRE`, `FLD`, `VEH`, `MED`, `LND`).
- **No mobile HTTP/online sync and no Roster Sync QR in `v1.0`** (mobile provisioning stays 100% offline via Personal Onboarding QR + Shared Catalog Sync QR; peer teammates are auto-discovered over RF by `call_sign`).
- **No `name` mutation on `incident_types`, no deletion/deactivation of the 5 `is_system = true` defaults, and no hard-delete of referenced custom types** (`DELETE` allowed only when `is_system = false` and zero `incident_reports` reference it; otherwise soft-deactivate via `is_active = false`).
- **No code or UI reused from `../web/`.**

### 2.3 Locked Technology Stack (100% Free & Open-Source)

| Layer | Technology | Role in SAFER 247 |
| --- | --- | --- |
| **Frontend (Web)** | **React + Vite + Tailwind CSS** | Responsive SPA (`360 px` + desktop), built to static files served by Nginx. |
| **Maps, Charts, QR & Exports** | **Leaflet + OpenStreetMap**, **Recharts**, **`qrcode.react`**, **SheetJS (`xlsx`)**, **jsPDF** | Interactive map (Incident Markers, Responder Tracking, 24-Barangay Heatmap), dashboard analytics, client-side printable SVG QR codes (Onboarding & Catalog Sync), and CSV/XLSX/PDF exports. |
| **Backend REST API** | **Python 3.12 + FastAPI + Uvicorn** | `/api/v1/*` JSON REST API, auto-generated OpenAPI 3 (`/api/docs`), Argon2 + Pure JWT Bearer auth, and SSE live updates. |
| **Database & GIS** | **PostgreSQL 17 + PostGIS** | Relational database (11 tables) + spatial queries (`ST_Contains` barangay auto-resolution, `ST_Distance` nearest responders). |
| **ORM & Migrations** | **SQLAlchemy 2.0 + GeoAlchemy2 + Alembic** | Parameterized ORM queries (SQLi protection) and versioned schema migrations. |
| **Enabling Tech (`rf-gateway`)** | **Linux Direwolf**, **`pyham_kiss`**, **`pyham_ax25`**, SAFER 247 APRS L3 codecs | Containerized 1200-baud Bell 202 AFSK / AX.25 / APRS audio demodulator & modulator. |
| **Mobile App (`../mobile/`)** | **Android (Kotlin + Jetpack Compose + Java DSP: `javAX25`)** | Offline field responder app transmitting/receiving acoustic APRS audio. |
| **Testing & Linting** | **Pytest + httpx + pytest-cov**, **Ruff**, **Vitest + React Testing Library**, **ESLint** | Automated backend (`≥ 60%` coverage) & frontend tests and CI lint gates. |
| **Containers & Proxy** | **Docker + Docker Compose + Caddy** | Single `docker compose up -d` stack; Caddy serves `/` and `/api/*` as the only open port (`:8080`). |
| **Hosting & CI/CD** | **Ubuntu VM + Cloudflare Tunnel + GitHub Actions (self-hosted runner)** | Free stable public HTTPS URL and automated lint, test, migrate, and deploy on merge to `main`. |

---

## 3. User Roles & Permissions Matrix (`B4`, `F5`)

### 3.1 Real-World Role Definitions

| Role | Platform | Real-World Persona | Primary Responsibility |
| --- | --- | --- | --- |
| **`responder`** | Android Mobile App (`../mobile/`) | Firefighter, medic, or rescue volunteer in the field | Operates offline over RF/acoustic audio; enters Admin-issued call sign; sends Quick Messages, Incident Reports, and periodic Location Beacons; receives Command Center broadcasts and dispatches. |
| **`dispatcher`** | Command Center Web App | LDRRMO Radio Operator / 911 Dispatcher | Monitors live incoming RF packets via the always-on Acoustic Mic Bridge; verifies incidents; reviews PostGIS nearest responders; dispatches rescue teams; sends two-way APRS broadcasts & advisories; tracks responder beacon trails; logs operational notes; exports reports. |
| **`admin`** | Command Center Web App | DRRMO Operations Chief / IT Admin | Holds full operational access plus exclusive administrative ownership: creates/manages Web User accounts & roles, onboards Field Responders (issuing official call signs & reviewing unregistered call signs), manages San Fernando Barangays, performs hard deletes, and configures HQ/station settings. |

### 3.2 Server-Enforced RBAC Permissions Matrix

| Resource / Capability | `dispatcher` | `admin` | Server Response if Unauthorized |
| --- | :---: | :---: | :---: |
| Login / Refresh / Logout / Own Profile (`/api/v1/auth/*`) | ✅ | ✅ | `401` |
| Operations Dashboard (`/api/v1/dashboard/summary`) | ✅ Read | ✅ Read | `401` |
| Map View (Markers, Responder Tracking & Trails, Barangay Heatmap) | ✅ Read | ✅ Read | `401` |
| Incident Reports (`GET`, `POST`, `PATCH`, verify, dispatch, resolve, export) | ✅ Read/Write | ✅ Full | `403` on `DELETE` |
| Incident Reports (`DELETE /api/v1/incident-reports/{id}`) | ❌ | ✅ | `403 Forbidden` |
| Incident Notes (`GET`, `POST /api/v1/incident-reports/{id}/notes`) | ✅ | ✅ | `401` |
| Nearest Active Responders (`GET /api/v1/incident-reports/{id}/nearest-responders`) | ✅ | ✅ | `401` |
| APRS Broadcast Messaging (`GET`, `POST`, `POST /{id}/resend`) | ✅ | ✅ | `401` |
| Advisory Templates (`GET`, `POST`, `PATCH`) | ✅ Read/Write | ✅ Full | `403` on `DELETE` |
| Advisory Templates (`DELETE /api/v1/advisory-templates/{id}`) | ❌ | ✅ | `403 Forbidden` |
| Field Responders (`GET`, `GET /{id}`, `GET /{id}/locations`) | ✅ Read-only | ✅ Full | `403` on write/delete |
| Field Responders Onboarding & Registry (`POST`, `PATCH`, `DELETE`, `GET /{id}/onboarding-qr`) | ❌ | ✅ | `403 Forbidden` |
| RF Gateway Status & Acoustic Audio Ingest/TX | ✅ | ✅ | `401` |
| User & Role Management (`/api/v1/users/*`) | ❌ | ✅ Full CRUD | `403 Forbidden` |
| Barangay Reference Data (`GET` list/detail) | ✅ Read-only | ✅ Full CRUD | `403` on write/delete |
| Incident Type Reference Data (`GET`, `POST`, `PATCH`, `DELETE` unused custom only — 5 protected `is_system` defaults; immutable `name`) | ✅ Read-only | ✅ Create / Edit / Soft-Deactivate / Delete Unused | `403` non-admin / `409` used / `422` `is_system` |
| Shared Catalog Sync QR (`GET /api/v1/settings/catalog-qr`) | ✅ Read | ✅ Read | `401` |
| HQ Coordinates & Radio Timing Settings (`PATCH /api/v1/settings`; AX.25 source fixed to `S247`) | ❌ Read-only | ✅ Read/Write | `403 Forbidden` |

---

## 4. Core User Stories & Acceptance Criteria

### US-01: Secure Login & Role-Based Workspace (`F5`, `B3`, `B4`, `Q4`)
- *As an `admin` or `dispatcher`, I want to sign in with my username and password so that I only access tools authorized for my role.*
- **Acceptance Criteria:**
  - `POST /api/v1/auth/login` verifies Argon2 hash and returns JWT `access_token` (1 hr) + `refresh_token` (7 days) + user object (`id`, `username`, `full_name`, `role`).
  - Excessive failed attempts trigger `429 Too Many Requests` (login rate limiting).
  - Sidebar hides Admin links (`Users`, `Barangays`, `Incident Types` management) and Responder Onboarding / Delete buttons for `dispatcher`.
  - Direct API calls by a `dispatcher` to admin-only routes return HTTP `403 Forbidden` in the unified error JSON format.

### US-02: Always-On Acoustic Mic Bridge & Incoming RF Decoding (`T1`, `T2`, `T3`)
- *As a `dispatcher`, I want the web app's acoustic microphone bridge to stay continuously active across all pages with a visible header indicator so that incoming Android APRS packets are decoded automatically while I navigate the Command Center.*
- **Acceptance Criteria:**
  - Global top header displays a live status indicator (`RF Listening` with audio level bar, `Enable Mic` prompt if browser permission is pending, or red `RF Gateway Offline` fallback banner when `rf-gateway` is unreachable).
  - Browser captures raw `48 kHz` mono PCM (with echo cancellation, noise suppression, and auto-gain control **disabled**) and posts audio strictly to `POST /api/v1/rf/audio-ingest` (zero DSP in browser; `T2`).
  - FastAPI forwards PCM to the internal `rf-gateway` Docker container (Linux Direwolf), parses AX.25/APRS using `radio/` codecs (enforcing the fixed `S247` AX.25 source network filter so unrelated ham APRS packets are ignored before DB persistence, normalizing sender call sign to UPPERCASE trimmed, and accepting any valid 1–24 char printable ASCII `<TYPE_NAME>` plus legacy `FRE`/`FLD`/`VEH`/`MED`/`LND` RX aliases), resolves Barangay via PostGIS `ST_Contains`, and persists the resulting Beacon / Quick Message / Incident Report.
  - **Idempotent Retransmit & Echo Deduplication:** Retransmitted `[IR]` packets matching an existing `(responder_id, report_code)` never crash or duplicate the incident (they link/update cleanly as a re-received copy). Identical `(sender, tag, body)` `[QM]` and `[BCN]` packets arriving within a **~15-second echo window** are suppressed as repeater/chunk-boundary echoes, while deliberate retransmits after 15 s are recorded normally.
  - **Never-Drop Safety (Within `S247` Network):** Incoming `S247` `[IR]` packets carrying an unlisted incident type name (e.g., mobile `"Other"` custom hazard like `"Sinkhole"` or a prank like `"Hotdog"`) are never auto-added to `incident_types`; they are persisted with `incident_type_id = NULL` + `raw_incident_type_name` preserved and flagged **`Unlisted Type: <name>`**. Incoming packets from a deactivated responder (`is_active = false`) are still persisted and flagged **`Inactive Responder`**.
  - Real-time updates appear on Messaging, Map, and Dashboard automatically (SSE or short polling).
  - During outgoing TX speaker playback, mic capture auto-mutes for playback duration + `500 ms` settle tail to prevent acoustic self-decoding.

### US-03: Incident Lifecycle & Simple Dispatch (`B2`, `F2`, `T1`, `T6`)
- *As a `dispatcher`, I want to verify incoming RF incident reports, see PostGIS-ranked nearest active responders, assign a responder, optionally broadcast an APRS dispatch Quick Message, add operational notes, dismiss false alarms, and mark incidents resolved.*
- **Acceptance Criteria:**
  - Incoming APRS `[IR|...]` creates an `IncidentReport` with `status = "open"`, `responder_id` (reporter), `assigned_responder_id = null`, `raw_incident_type_name`, matched `incident_type_id` (nullable if unlisted type), and auto-resolved `barangay_id` via PostGIS `ST_Contains`.
  - Incident Detail displays an explicit unverified-RF disclaimer badge (`T6`), **`Unregistered Call Sign`**, **`Inactive Responder`**, or **`Unlisted Type: <name>`** warning badges when applicable, mini-map, and PostGIS `ST_Distance` Nearest Active Responders list (strictly filtering `is_active = true` responders with latest `[BCN]` GPS location).
  - Dispatcher transitions status across **`open → verified → dispatched → resolved`** or marks false alarms/pranks **`dismissed`** via `PATCH /api/v1/incident-reports/{id}` (keeping `dismissed` separate from real `resolved` emergency KPIs; Admins can permanently delete spam reports via `DELETE`).
  - Dispatching sets `assigned_responder_id` and `status = "dispatched"`. An optional checkbox (checked by default) pre-fills a `≤ 175`-char standard APRS Quick Message (`DISPATCH <CALL_SIGN>: <Type> at <Barangay> (<RPT_ID>)`), generates Bell 202 AFSK WAV via `rf-gateway`, and plays it acoustically for the Android app to receive as a normal Quick Message.
  - **Closed-Loop Mobile Dispatch Alert & ACK Convention (Zero Wire Changes):** On mobile, incoming `[QM]` text starting with `DISPATCH <MY_CALL_SIGN>:` triggers a high-priority Dispatch Alert with a 1-tap **"Acknowledge (En Route)"** button sending a normal `[QM|<MY_CALL_SIGN>]ACK <RPT_CODE> En route`. On Web, incoming `ACK <RPT_CODE>` messages appear in Messaging and auto-append a timestamped Operational Note on the matching incident report.
  - Dispatchers can log manual incident reports (`POST /api/v1/incident-reports`) using a validated form + map pin picker, reclassify `Unlisted Type` reports via Edit, add timestamped notes (`POST /api/v1/incident-reports/{id}/notes`), and export filtered reports as **CSV, XLSX, or PDF**.

### US-04: Two-Way APRS Broadcast Messaging & Advisory Templates (`B2`, `T3`)
- *As a `dispatcher`, I want to compose and send APRS Quick Messages (or pick reusable Advisory Templates) with HQ or Map Pin coordinates and resend failed/queued messages.*
- **Acceptance Criteria:**
  - Composer enforces the `≤ 175`-character printable ASCII payload limit with a live byte counter and lets the dispatcher pick an **Advisory Template** (`/api/v1/advisory-templates`) and HQ vs. custom Map Pin GPS coordinates.
  - `POST /api/v1/messages` saves the message, calls `rf-gateway` to modulate Bell 202 AFSK `48 kHz` WAV, returns the WAV to play out of the laptop speaker, and transitions status `queued → sending → audio_complete` (with `message_transmission_attempts` tracked).
  - **Graceful Fallback (`T3`):** If `rf-gateway` is stopped/unavailable, the message is still saved safely with `status = "queued"`, the API returns a clear non-crashing response, and the UI displays an offline warning banner; clicking **Resend** (`POST /api/v1/messages/{id}/resend`) transmits once `rf-gateway` returns.

### US-05: Field Responder Onboarding (Offline QR), Call Sign Governance & Beacon Tracking (`B2`, `F2`, `F5`)
- *As an `admin`, I want to onboard new field responders with immutable uppercase call signs and printable offline Onboarding QR cards, and review unregistered or inactive RF call signs; as a `dispatcher`, I want to view responder profiles and their live GPS beacon trails on the Map.*
- **Acceptance Criteria:**
  - Admin creates/edits/deactivates/deletes responders (`POST/PATCH/DELETE /api/v1/responders`). Call signs are normalized to **UPPERCASE trimmed** (e.g., `FIRE-01`) and are **immutable once created** (`PATCH` edits `display_name`, `team_type`, `assigned_barangay_id`, `is_registered`, or `is_active`; unused typo'd responders can be deleted, or a retiring call sign deactivated and a new one issued).
  - Admin opens a printable **Responder Onboarding Card** modal backed by `GET /api/v1/responders/{id}/onboarding-qr` rendering a **100% offline self-contained QR SVG** (`S247:1`, `t: "onboard"`) via `qrcode.react` alongside the human-readable call sign.
  - **Mobile Onboarding & Peer Discovery Contract:** On first launch, the Android app prompts to scan the Personal Onboarding QR (seeding local Room DB with responder identity, radio defaults, `catalog_version`, and all incident types, and locking `call_sign` until re-scanned), with a tucked-away **"Emergency Manual Mode"** fallback (5 baseline types + warning that packets will appear as Unregistered at HQ). Personal QRs contain no peer list—mobile keys messages/incidents/peers by `call_sign` and auto-discovers teammates onboarded later over RF. Missed dead-zone reports recover cleanly by tapping **Retransmit** near HQ.
  - If an APRS packet (`[BCN]`, `[QM]`, or `[IR]`) arrives from a call sign not yet in `responders`, the system **never drops the packet**—it auto-creates a responder row with `is_registered = false`, flags it with an amber **`Unregistered Call Sign`** badge in the UI, and allows the Admin to register/approve it with one click.
  - If an APRS packet arrives from a deactivated responder (`is_active = false`), the system **never drops the packet**—it persists the packet, keeps the responder excluded from PostGIS nearest-active dispatch pickers, and flags the packet/incident with an **`Inactive Responder`** warning badge.
  - Location Beacons (`[BCN]`) append points to `responder_locations` (auto-resolving current Barangay via `ST_Contains`) and render live markers + polyline trails on Map View and Responder Detail.

### US-06: Administrative Management & Dynamic Incident Types (`admin` Only) (`B2`, `B4`, `F5`)
- *As an `admin`, I want full CRUD over Web Users & Roles and San Fernando Barangays, configurable HQ/radio timing settings, and controlled management of Dynamic Incident Types with a printable Shared Catalog Sync QR so all field phones stay synced offline.*
- **Acceptance Criteria:**
  - No public self-registration route exists; only `admin` can create/edit/deactivate/delete users via `/api/v1/users`.
  - Admin can manage Barangays (`/api/v1/barangays`, seeded from all 24 official PSGC San Fernando polygons in `san-fernando-barangays.geojson`).
  - **Dynamic Incident Types (`/api/v1/incident-types`):** The 5 baseline types (`Fire`, `Flood`, `Vehicular Accident`, `Medical`, `Landslide`) are seeded with `is_system = true` (cannot be deleted or deactivated, matching fresh Android APK installs). Admin can **Create** custom 1–24 char printable ASCII names (no `|`, `[`, `]`, e.g., `Earthquake`, `Typhoon`, `Hazmat`), **Edit / Soft-Deactivate (`is_active = false`)** via `PATCH` (`name` is immutable once created), and **Hard-Delete (`DELETE`) ONLY when `is_system = false` and zero incident reports reference it** (`409 Conflict` if referenced, `422` if `is_system = true`). Admins can also promote a legitimate `Unlisted Type` from a field report into an official Incident Type.
  - **Mobile Sync & Unsynced Display:** Every `incident_types` or radio-setting write auto-increments `system_settings.catalog_version`. Both `admin` and `dispatcher` can open/print the **Shared Catalog Sync QR** (`GET /api/v1/settings/catalog-qr`, `t: "catalog"`). Mobile shows synced chips plus an **`Other (Custom)`** (1–24 char) input for surprise field hazards; unsynced phones display incoming unknown type names in a neutral gray badge without adding them to their New Report picker, upgrading the badge color automatically on the next QR sync.

---

## 5. Shared RF Wire Protocol & Offline QR Provisioning Contracts (Locked with `../mobile/` & `../radio-web/`)

Reused directly from `../radio-web/backend/radio/` (`protocol.py`, `aprs_rx.py`, `codecs/*`) with a matching Python `aprs_tx.py` encoder:

| Parameter | Locked Specification |
| --- | --- |
| **Audio Format** | `48,000 Hz`, Mono (1 ch), Signed 16-bit Little-Endian (`PCM16`) |
| **Modulation** | Bell 202 AFSK, 1200 baud (1200 Hz Mark / 2200 Hz Space), NRZI, HDLC + CRC-CCITT |
| **AX.25 Envelope** | UI Frame (`Control = 0x03`, `PID = 0xF0`), Destination `APRS`, **Fixed Network Source `S247` (any SSID `0–15`; `AprsRx` drops non-`S247` frames)**, Info `≤ 256` bytes |
| **GPS Position Format** | `/<HHMMSS>h<DDMM.mm><N\|S>/<DDDMM.mm><E\|W>><SAFER247_TAG><BODY>` (symbol `>` responder, `-` HQ) |
| **No-GPS Fallback** | `:ALL      :<SAFER247_TAG><BODY>` (rejected for `[BCN]`, accepted for `[QM]` & `[IR]`) |
| **Max Body Length** | `[QM]`: `≤ 175` printable ASCII chars; `[IR]`: `≤ 155` printable ASCII chars (`27 + 4 + 24 + 1 + 24 + 1 + 12 + 5 + 155 = 253 ≤ 256` bytes worst-case) |
| **Supported Tags (MVP)** | 1. `[BCN\|<SENDER>]` — Location Beacon<br>2. `[QM\|<SENDER>]<TEXT>` — Quick Message (convention: `DISPATCH <CALL_SIGN>: ...` & `ACK <RPT_CODE> ...`)<br>3. `[IR\|<SENDER>\|<TYPE_NAME>\|<RPT_ID>]<DESC>` — Incident Report (`<TYPE_NAME>` is 1–24 single-line printable ASCII chars excluding `\|`, `[`, `]`; RX also maps legacy 3-char aliases `FRE`/`FLD`/`VEH`/`MED`/`LND` → canonical baseline names and never drops valid `S247` reports) |

### 5.1 Offline QR Provisioning Contract (`S247:1`)

FastAPI generates canonical compact JSON payloads wrapped with the `S247:1:` versioned magic prefix (allowing instant rejection of non-SAFER247 QR codes), and React renders printable QR SVGs client-side via `qrcode.react`:

1. **Personal Onboarding QR (`GET /api/v1/responders/{id}/onboarding-qr`, `admin`-only):**
   ```text
   S247:1:{"t":"onboard","v":2,"r":{"cs":"FIRE-01","dn":"Juan Dela Cruz","tm":"Fire","bg":"Halapitan"},"rf":{"st":"S247","tx":600,"bi":300},"it":[{"n":"Fire","col":"#DC2626","a":1},{"n":"Flood","col":"#2563EB","a":1},{"n":"Vehicular Accident","col":"#D97706","a":1},{"n":"Medical","col":"#E11D48","a":1},{"n":"Landslide","col":"#EA580C","a":1},{"n":"Earthquake","col":"#7C3AED","a":1}]}
   ```
2. **Shared Catalog Sync QR (`GET /api/v1/settings/catalog-qr`, authenticated read-only):**
   ```text
   S247:1:{"t":"catalog","v":3,"rf":{"st":"S247","tx":600,"bi":300},"it":[{"n":"Fire","col":"#DC2626","a":1},...]}
   ```

- **Field Keys:** `t` = QR type (`"onboard"` \| `"catalog"`), `v` = `catalog_version` integer, `r` = responder block (`cs` call sign, `dn` display name, `tm` team type, `bg` assigned barangay name or `null`), `rf` = radio defaults (`st` fixed `"S247"` network ID, `tx` TXDELAY ms, `bi` beacon interval sec), `it` = incident types array (`n` 1–24 char display name, `col` hex color, `a` `1`/`0` active flag).
- **Mobile Guardrails:** `t: "onboard"` seeds identity + radio settings + incident types and locks `call_sign`; `t: "catalog"` updates radio settings + incident types only (never wipes identity or messages). If scanned `v < local_v`, mobile prompts a downgrade warning before overwriting.

---

## 6. Database Schema (`D1`, `D2`, `D3`, `D4`)

**Engine:** PostgreSQL 17 + PostGIS (`postgis/postgis:17-3.5-alpine`), schema managed strictly by **Alembic migrations** in `backend/alembic/`, seeded by `backend/app/db/seed.py`.

### Entities (11 Normalized Tables)

1. **`users`** — `id (UUID PK)`, `username (TEXT UNIQUE)`, `full_name (TEXT)`, `password_hash (TEXT Argon2)`, `role (TEXT CHECK IN ('admin','dispatcher'))`, `is_active (BOOL)`, `created_at`, `updated_at`
2. **`barangays`** — `id (BIGINT PK)`, `psgc_code (TEXT UNIQUE NULL)`, `name (TEXT UNIQUE)`, `area_km2 (FLOAT NULL)`, `boundary (Geometry MULTIPOLYGON 4326, GiST index)`, `centroid (Geography POINT 4326)`, `created_at`
3. **`incident_types`** — `id (BIGINT PK)`, `name (TEXT UNIQUE, 1–24 printable ASCII chars excl. |[], immutable once created)`, `description (TEXT NULL)`, `color_hex (TEXT)`, `is_system (BOOL DEFAULT false; true for the 5 baseline RF defaults)`, `is_active (BOOL DEFAULT true)`
4. **`responders`** — `id (UUID PK)`, `call_sign (TEXT UNIQUE, 1–24 chars, normalized UPPERCASE trimmed, immutable once created)`, `display_name (TEXT NULL)`, `team_type (TEXT, e.g. Fire/Rescue/Medical/General)`, `assigned_barangay_id (FK -> barangays SET NULL)`, `is_registered (BOOL DEFAULT true; false for auto-discovered RF call signs)`, `is_active (BOOL DEFAULT true; false flags incoming RF with Inactive Responder warning)`, `onboarded_by_user_id (FK -> users SET NULL)`, `last_seen_at (TIMESTAMPTZ NULL)`, `created_at`, `updated_at`
5. **`responder_locations`** — `id (BIGINT PK)`, `responder_id (FK -> responders CASCADE)`, `barangay_id (FK -> barangays SET NULL)`, `received_message_id (FK -> messages SET NULL)`, `location (Geography POINT 4326, GiST index)`, `recorded_at (TIMESTAMPTZ)`, `received_at (TIMESTAMPTZ)`
6. **`messages`** — `id (UUID PK)`, `direction (TEXT CHECK IN ('incoming','outgoing'))`, `sender_responder_id (FK -> responders NULL)`, `sender_user_id (FK -> users NULL)`, `body (TEXT)`, `raw_tnc2 (TEXT NULL)`, `decoded_payload (JSONB NULL)`, `location (Geography POINT 4326, GiST index)`, `transmission_status (TEXT CHECK IN ('received','queued','preparing','sending','audio_complete','failed','canceled'))`, `sent_at (TIMESTAMPTZ NULL)`, `received_at (TIMESTAMPTZ NULL)`, `created_at`
7. **`message_transmission_attempts`** — `id (BIGINT PK)`, `message_id (FK -> messages CASCADE)`, `attempt_number (INT > 0)`, `status (TEXT)`, `result_details (TEXT NULL)`, `attempted_at (TIMESTAMPTZ)`, `UNIQUE(message_id, attempt_number)`
8. **`advisory_templates`** — `id (UUID PK)`, `title (TEXT UNIQUE)`, `category (TEXT)`, `body (TEXT, ≤ 175 chars)`, `created_by_user_id (FK -> users SET NULL)`, `created_at`, `updated_at`
9. **`incident_reports`** — `id (UUID PK)`, `report_code (TEXT NOT NULL)`, `source_message_id (FK -> messages SET NULL UNIQUE)`, `incident_type_id (FK -> incident_types SET NULL)`, `raw_incident_type_name (TEXT NULL, preserves incoming RF type name even if unlisted)`, `responder_id (FK -> responders SET NULL, reporter)`, `assigned_responder_id (FK -> responders SET NULL, dispatched unit)`, `created_by_user_id (FK -> users SET NULL, for manual logs)`, `barangay_id (FK -> barangays SET NULL, auto-resolved via ST_Contains)`, `location (Geography POINT 4326, GiST index)`, `location_description (TEXT NULL)`, `details (TEXT)`, `status (TEXT CHECK IN ('open','verified','dispatched','resolved','dismissed'))`, `source (TEXT CHECK IN ('rf_aprs','manual'))`, `reported_at (TIMESTAMPTZ)`, `verified_at (TIMESTAMPTZ NULL)`, `dispatched_at (TIMESTAMPTZ NULL)`, `resolved_at (TIMESTAMPTZ NULL)`, `dismissed_at (TIMESTAMPTZ NULL)`, `created_at`, `updated_at`, with `UNIQUE(responder_id, report_code)` for idempotent RF deduplication + partial `UNIQUE(report_code) WHERE responder_id IS NULL` for manual reports
10. **`incident_notes`** — `id (UUID PK)`, `incident_report_id (FK -> incident_reports CASCADE)`, `user_id (FK -> users SET NULL)`, `note (TEXT)`, `created_at (TIMESTAMPTZ)`
11. **`system_settings`** *(key-value singleton)* — `key (TEXT PK)`, `value (JSONB)` for configurable HQ coordinates (`7.9186, 125.3286`), default TX delay (`600` ms), default beacon interval (`300` s), and `catalog_version` (`1`, auto-incremented on any `incident_types` or radio-setting write). *(AX.25 protocol source is fixed to `"S247"`.)*

### Seed Data (`backend/app/db/seed.py`)
- **24 Official Barangays:** Loaded directly from `backend/data/san-fernando-barangays.geojson` (`ST_Multi(ST_GeomFromGeoJSON(...))` + `ST_Centroid(...)`).
- **5 Baseline Incident Types (`is_system = true`):** `Fire`, `Flood`, `Vehicular Accident`, `Medical`, `Landslide`.
- **2 Demo Accounts (sample data only):** `admin` (`admin` role) and `dispatcher` (`dispatcher` role) with strong seeded passwords documented in `README.md`.
- **Sample Operational Data:** 5 registered responders (UPPERCASE call signs) with realistic San Fernando beacon coordinates, 4 reusable advisory templates, 15 sample incident reports across barangays & statuses, sample messages, and initial `system_settings` (`catalog_version = 1`, `tx_delay_ms = 600`, `beacon_interval_sec = 300`).

---

## 7. REST API Specification (`B1–B9`, Section 6 Standards)

### 7.1 Mandatory Conventions
- **Base Path:** `/api/v1` (except `GET /api/health` and OpenAPI UI at `GET /api/docs` + `GET /api/openapi.json`).
- **Status Codes:** `200` (OK), `201` + `Location` header (Created), `204` (Deleted), `400` (Bad Request), `401` (Unauthorized), `403` (Forbidden), `404` (Not Found), `409` (Conflict), `422` (Validation/Business Rule), `429` (Too Many Requests), `500` (Server Error — zero stack trace leaked).
- **Unified Error Format (Section 6.2):**
  ```json
  {
    "error": {
      "code": "VALIDATION_ERROR",
      "message": "Some fields are invalid.",
      "details": [{ "field": "username", "message": "Field required." }]
    }
  }
  ```
- **List Envelope (Section 6.3):** Query params `?page=1&limit=20&sort=-created_at&q=keyword` plus resource filters:
  ```json
  {
    "data": [],
    "meta": { "page": 1, "limit": 20, "total": 42, "total_pages": 3 }
  }
  ```
- **Timestamps:** ISO 8601 UTC (`2026-11-29T08:30:00Z`); frontend formats to `Asia/Manila`.
- **Logging (`B9`):** Structured request/error middleware logging method, path, status, latency ms, and user ID; strictly redacts `Authorization`, passwords, and tokens.

### 7.2 Endpoint Inventory

| Group | Method & Path | Summary | Role |
| --- | --- | --- | --- |
| **Health & Docs** | `GET /api/health` | Returns `{ status, version: APP_VERSION, database, rf_gateway }` | Public |
| | `GET /api/docs` / `GET /api/openapi.json` | Interactive Swagger UI + OpenAPI 3 spec (exported to `docs/03-api/openapi.yaml`) | Public |
| **Auth** | `POST /api/v1/auth/login` | Rate-limited login → JWT access + refresh tokens | Public |
| | `POST /api/v1/auth/refresh` | Exchange refresh token for new access token | Public |
| | `GET /api/v1/auth/me` | Current authenticated user profile | Auth |
| **Dashboard** | `GET /api/v1/dashboard/summary` | Incident KPIs, status/type/barangay distributions, hourly/daily/monthly timelines, RF gateway status | Auth |
| **Incidents** *(Full CRUD)* | `GET /api/v1/incident-reports` | Paginated, filtered (`status`, `type`, `barangay_id`, `source`, `date_from`, `date_to`, `q`), sorted | Auth |
| | `GET /api/v1/incident-reports/{id}` | Full detail + reporter + assigned responder + barangay + notes | Auth |
| | `POST /api/v1/incident-reports` | Create manual report (`201 + Location`); auto-resolves Barangay via PostGIS `ST_Contains` | Auth |
| | `PATCH /api/v1/incident-reports/{id}` | Update details, reclassify type, transition status (`open`/`verified`/`dispatched`/`resolved`/`dismissed`), or `assigned_responder_id` | Auth |
| | `DELETE /api/v1/incident-reports/{id}` | Delete incident report (`204`) | `admin` |
| | `POST /api/v1/incident-reports/{id}/dispatch` | Assign responder + set `dispatched` + optional APRS Quick Message TX (returns TX WAV if enabled) | Auth |
| | `GET /api/v1/incident-reports/{id}/nearest-responders` | PostGIS `ST_Distance` ranked active responders with latest beacon coordinates | Auth |
| | `GET` / `POST /api/v1/incident-reports/{id}/notes` | List or append operational notes (`201 + Location`) | Auth |
| **Responders** *(Full CRUD)* | `GET /api/v1/responders` | Paginated, filtered (`is_registered`, `is_active`, `team_type`, `q`), sorted | Auth |
| | `GET /api/v1/responders/{id}` | Responder profile + latest location + assigned barangay | Auth |
| | `POST /api/v1/responders` | Onboard new responder (normalizes `call_sign` UPPERCASE trimmed; `201 + Location`) | `admin` |
| | `PATCH /api/v1/responders/{id}` | Edit profile / approve `is_registered = true` / toggle `is_active` (`call_sign` immutable) | `admin` |
| | `DELETE /api/v1/responders/{id}` | Delete responder (`204`) | `admin` |
| | `GET /api/v1/responders/{id}/onboarding-qr` | Canonical `S247:1` Personal Onboarding QR payload (`t: "onboard"`) | `admin` |
| | `GET /api/v1/responders/{id}/locations` | Paginated historical `[BCN]` GPS track for responder | Auth |
| | `GET /api/v1/responders/tracking` | Latest position + recent polyline trail per active responder (for Map View) | Auth |
| **Messages** | `GET /api/v1/messages` | Paginated, filtered (`direction`, `status`, `q`, `date_from`, `date_to`), sorted | Auth |
| | `GET /api/v1/messages/{id}` | Single message + transmission attempts | Auth |
| | `POST /api/v1/messages` | Compose & transmit APRS Quick Message (`201 + Location`, returns AFSK WAV or graceful queued fallback) | Auth |
| | `POST /api/v1/messages/{id}/resend` | Re-transmit failed/queued/sent message via `rf-gateway` | Auth |
| **Templates** *(Full CRUD)* | `GET` / `POST` / `PATCH` / `DELETE /api/v1/advisory-templates[/{id}]` | CRUD for reusable `≤ 175`-char APRS broadcast templates (`DELETE` is `admin`-only) | Auth / `admin` |
| **RF Gateway** *(T2, T3)* | `GET /api/v1/rf/status` | Live health & mode of `rf-gateway` container | Auth |
| | `POST /api/v1/rf/audio-ingest` | Accepts `48 kHz` PCM/WAV audio from Always-On Mic Bridge or test upload → decodes via `rf-gateway` → idempotent dedup & persistence (Beacon / Message / Incident + `ACK` auto-note) | Auth |
| | `GET /api/v1/rf/events` | Server-Sent Events (SSE) stream pushing new decoded packets/incidents/beacons to the UI | Auth |
| **Admin** *(Full CRUD)* | `GET` / `POST` / `PATCH` / `DELETE /api/v1/users[/{id}]` | Full CRUD for `admin` & `dispatcher` web accounts | `admin` |
| | `GET` / `POST` / `PATCH` / `DELETE /api/v1/barangays[/{id}]` | Barangay list (with GeoJSON polygons) & Admin CRUD | Read: Auth / Write: `admin` |
| | `GET` / `POST` / `PATCH` / `DELETE /api/v1/incident-types[/{id}]` | List all types; Admin creates custom 1–24 char names (`201 + Location`), edits/soft-deactivates (`name` immutable, `is_system` protected), or hard-deletes unused custom types (`409` if referenced, `422` if `is_system`); writes bump `catalog_version` | Read: Auth / Write: `admin` |
| | `GET /api/v1/settings/catalog-qr` | Canonical `S247:1` Shared Catalog Sync QR payload (`t: "catalog"`) | Auth |
| | `GET` / `PATCH /api/v1/settings` | HQ coordinates, radio timing defaults (`tx_delay_ms`, `beacon_interval_sec`), fixed `S247` network ID & `catalog_version` (`PATCH` bumps `catalog_version` on radio changes) | Read: Auth / Write: `admin` |

---

## 8. Frontend Architecture & Screen Inventory (`F1–F6`)

- **Stack:** React 18+ + Vite + Tailwind CSS + Leaflet (`react-leaflet` / `leaflet` + `leaflet.heat`) + Recharts + `qrcode.react` + `xlsx` (SheetJS) + `jspdf` / `jspdf-autotable` + Lucide Icons.
- **Visual Theme:** Clean Light Operational Command UI — crisp white/slate surfaces, dark navy sidebar (collapsible mobile drawer at `360 px`), high-contrast semantic emergency badges (Fire = red, Flood = blue, Medical = rose, Vehicular = amber, Landslide = orange, plus dynamic custom hex badges), accessible `<label>`s, keyboard focus rings, WCAG AA contrast (`F6`).
- **Global Top Header:** Always displays the **Always-On Acoustic Mic Bridge** status pill (`RF Listening` + live RMS level meter / `Enable Mic` prompt / red `RF Gateway Offline` fallback banner), user badge (`username` + `role`), and logout action.

### Screen Map (11 Distinct Responsive Screens ≥ 8 Required by `F2`)

| # | Route | Screen | Key Elements & Role Visibility |
| --- | --- | --- | --- |
| 1 | `/login` | **Login** | Username + password form, client validation, clear error display (`401`/`429`). |
| 2 | `/` | **Operations Dashboard** | KPI cards (Open/Verified/Dispatched/Resolved, Registered Responders, RF Gateway Status), incident frequency charts, incident type & barangay breakdown, recent incidents. |
| 3 | `/messaging` | **APRS Broadcast Messaging** | Live feed (search/filter/pagination), Quick Message composer with `175`-char counter, Advisory Template picker, HQ vs. Map Pin GPS selector, TX status badges, Resend/Retransmit, automatic AFSK audio playback + half-duplex mic mute. |
| 4 | `/map` | **Live Map View** | Interactive OpenStreetMap + 24 San Fernando barangay polygons; 3 switchable layers/modes: **Incident Markers**, **Responder Tracking & Beacon Trails**, **Barangay Heatmap**. |
| 5 | `/incidents` | **Incident Reports List** | Server-paginated table with search, status/type/barangay/date filters, column sorting, **Export modal (CSV, XLSX, PDF)**, New Incident button, Admin-only Delete. |
| 6 | `/incidents/:id` | **Incident Report Detail** | Unverified-RF notice (`T6`), Unregistered/Inactive Responder & `Unlisted Type` warning badges (with reclassify / Admin promote-type action), mini-map, **PostGIS Nearest Active Responders** panel, **Simple Dispatch** control (responder select + optional APRS Quick Message checkbox), status transition buttons (including **Dismiss** for false alarms), Operational Notes timeline (including RF `ACK` auto-notes). |
| 7 | `/incidents/new` & `/incidents/:id/edit` | **Create / Edit Incident** | Validated form with active Incident Types, interactive Leaflet map pin picker (shows live PostGIS Barangay lookup), location description, details. |
| 8 | `/responders` & `/responders/:id` | **Field Responders & Onboarding** | Searchable/paginated directory highlighting **`Unregistered Call Sign`** & **`Inactive Responder`** badges; Responder Detail with live coords & beacon trail history. **Admin-only:** `+ Onboard Responder` form, printable **Personal Onboarding QR Card** modal (`qrcode.react`), Approve/Edit/Deactivate/Delete. |
| 9 | `/templates` | **Advisory Templates** | Paginated list & create/edit modal for reusable `≤ 175`-char APRS broadcasts; Admin-only Delete. |
| 10 | `/rf-gateway` | **RF Gateway & Audio Test** | Live `rf-gateway` container health + graceful fallback status (`T3`), Acoustic Mic status/controls, and WAV file test uploader (for acoustic-free verification/grading). |
| 11 | `/admin/users`, `/admin/barangays`, `/admin/incident-types`, `/settings` | **Administration & Settings** | **Admin-only** sidebar section for User/Role CRUD, Barangay GeoJSON CRUD, Dynamic Incident Types (`is_system` protected + custom 1–24 char names, delete-unused / soft-deactivate) with printable **Shared Catalog Sync QR** modal, and HQ/Radio Settings (fixed `S247` network ID); Dispatcher sees personal account info + read-only **Shared Catalog Sync QR** in `/settings`. |

---

## 9. Containerized Deployment & CI/CD Architecture (`DP1–DP6`, `Q1–Q5`)

### 9.1 Repository Layout (`itsd85/`)
```text
itsd85/
├── backend/                     # FastAPI, Alembic, PostGIS models, seed, radio codecs, pytest, Dockerfile
│   └── data/san-fernando-barangays.geojson
├── rf-gateway/                  # Linux Direwolf + KISS TCP + AFSK WAV encode/decode HTTP service, Dockerfile
├── frontend/                    # React + Vite + Tailwind + Leaflet SPA, Vitest/RTL tests, Nginx Dockerfile
├── deploy/
│   └── Caddyfile                # Reverse proxy: /api/* -> api:8000, / -> web:80 + OWASP security headers
├── docs/
│   └── 03-api/openapi.yaml      # Exported OpenAPI 3 specification
├── scripts/
│   ├── backup_db.sh             # D4 pg_dump backup script
│   └── restore_db.sh            # D4 psql restore script
├── .github/workflows/ci-cd.yml  # PR lint+tests+coverage+build; push to main auto-deploy + /api/health SHA check
├── compose.yaml                 # Single-command 6-container stack
├── .env.example                 # All required environment variables with dummy values
├── PRD.md                       # This specification
└── README.md                    # Exact ITSD 85 required headings + live URL + demo accounts
```

### 9.2 Docker Compose Topology (`DP1`, `DP2`, `DP6`)
```text
📱 Android Phone (Airplane Mode — Offline RF Acoustic Audio)
      │  ▲
      ▼  │  48 kHz Bell 202 AFSK Audio (through air)
💻 Chrome on Windows Laptop (Always-On Mic/Speaker Bridge at https://...)
      │  ▲  HTTPS (Cloudflare Tunnel)
      ▼  │
🐧 Ubuntu VM inside Windows Laptop (`docker compose up -d`):
   ┌─ tunnel (cloudflared) ──▶ proxy (Caddy, ONLY open port :8080)
   │                              ├── /       ──▶ web (Nginx static React build)
   │                              └── /api/*  ──▶ api (FastAPI :8000)
   │                                                ├──▶ db (postgis/postgis + volume `db-data`)
   │                                                └──▶ rf-gateway (Linux Direwolf + AFSK HTTP :8100)
   └─ GitHub Actions self-hosted runner (`[self-hosted, linux, deploy]`)
```

### 9.3 Quality, Security & Testing Targets (`Q1–Q5`, `D4`)
- **Q1 (Backend Tests):** `pytest` + `httpx` against a PostgreSQL/PostGIS service container in GitHub Actions; covers every endpoint's success + ≥ 1 failure case (`401`/`403`/`404`/`422`/`429`) with **`≥ 60%` backend line coverage** (`pytest-cov`).
- **Q2 (Frontend Tests):** Vitest + React Testing Library covering **Login** and **at least 1 main workflow** (Incident list/create/dispatch + role-gated UI check).
- **Q3 (Linting in CI):** `ruff check` on `backend/` & `rf-gateway/`; `eslint` on `frontend/`.
- **Q4 (OWASP Top 10):** Parameterized SQLAlchemy ORM queries, React XSS escaping, server-side RBAC on every protected route, Argon2 + expiring JWTs, strict `CORS` allowlist, login rate limiting (`429`), Caddy security headers (`X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`), zero secrets in repo.
- **Q5 (Secrets):** `.env` gitignored everywhere; real `.env` lives only on Ubuntu VM (`/home/deploy/secrets/finalproject.env`, `chmod 600`); `.env.example` lists every variable with dummy values.
- **D4 (Backup & Restore):** Tested `pg_dump` / `psql` scripts against the `db` container with restore date, file, and verified row counts recorded for D1 Chapter 7.

---

## 10. Requirement Traceability Quick Check

| Group | IDs Covered | How Satisfied in This PRD |
| --- | --- | --- |
| **Client** | `F1–F6` | Separate React/Vite SPA (`F1`), 11 screens (`F2`), validation & error alerts (`F3`), 360 px responsive (`F4`), `admin`/`dispatcher` role-gated UI (`F5`), labels/keyboard/contrast (`F6`). |
| **API** | `B1–B9` | `/api/v1/*` standards + unified `{ error }` (`B1`, `B5`), 5 full CRUD resources & 11 entities (`B2`), Argon2 + JWT (`B3`), 2-role server RBAC (`B4`), `{ data, meta }` pagination/filter/sort (`B6`), `/api/docs` + `openapi.yaml` (`B7`), `/api/health` (`B8`), redacted request/error logs (`B9`). |
| **Database** | `D1–D4` | PostgreSQL 17 + PostGIS with FKs/constraints (`D1`), Alembic + San Fernando GeoJSON seed (`D2`), env-only credentials (`D3`), tested `pg_dump`/`psql` scripts (`D4`). |
| **Quality** | `Q1–Q5` | `pytest` ≥ 60% cov (`Q1`), Vitest login + workflow (`Q2`), `ruff` + `eslint` (`Q3`), OWASP + rate limit + Caddy headers (`Q4`), `.env.example` + zero secrets (`Q5`). |
| **Deploy** | `DP1–DP6` | Single `compose.yaml` (`DP1`), Caddy proxy only open port (`DP2`), Cloudflare Tunnel public HTTPS (`DP3`), GitHub Actions PR + auto-deploy + `/api/health` SHA check (`DP4`), `main` ruleset (`DP5`), named `db-data` volume (`DP6`). |
| **Tech** | `T1–T3`, `T5–T6` | APRS RF + PostGIS (`T1`), REST-only access (`T2`), free Linux Direwolf `rf-gateway` container + graceful fallback banner (`T3`), reproducible SNR/acoustic & PostGIS benchmark hooks (`T5`), unverified-RF disclaimers + human verification + full FOSS license credits (`T6`). *(T4 omitted by scope choice.)* |
