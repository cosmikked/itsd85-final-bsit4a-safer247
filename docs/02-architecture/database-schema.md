# SAFER 247 (ITSD 85 Edition) — Database Schema Reference (`D1`)

> **Engine:** PostgreSQL 17 + PostGIS (`postgis/postgis:17-3.5-alpine`)  
> **Schema Management:** SQLAlchemy 2.0 + GeoAlchemy2 + Alembic (`backend/alembic/`)  
> **ERD Source:** [schema.dbml](./schema.dbml) *(paste directly into [dbdiagram.io](https://dbdiagram.io) to render the ERD)*  
> **Reference Spec:** [PRD.md](../../PRD.md) §6

---

## High-Level Table Groups (11 Normalized Tables)

| Group | Tables | Purpose |
| --- | --- | --- |
| **Access & Config** | `users`, `system_settings` | Command Center web accounts (`admin`/`dispatcher`) and HQ/radio/catalog configuration. |
| **GIS & Reference** | `barangays`, `incident_types`, `advisory_templates` | 24 official San Fernando barangay polygons, dynamic incident categories, and reusable APRS broadcast templates. |
| **Field Responders** | `responders`, `responder_locations` | Onboarded & RF-discovered field units plus their timestamped `[BCN]` GPS breadcrumb trails. |
| **RF Messaging** | `messages`, `message_transmission_attempts` | Two-way incoming/outgoing APRS packets (`[BCN]`, `[QM]`, `[IR]`) and outgoing audio TX/resend attempt logs. |
| **Incident Operations** | `incident_reports`, `incident_notes` | RF and manual emergency reports (`open → verified → dispatched → resolved` \| `dismissed`) and operational timeline notes. |

---

## Table-by-Table Reference

### 1. `users`
- **What it stores:** Web Command Center accounts (`admin` and `dispatcher` roles). Mobile field responders do **not** have rows here (they operate offline via `responders`).
- **When it is used:**
  - `POST /api/v1/auth/login`, `/refresh`, `/me` — Argon2 password verification and JWT issuance.
  - `/api/v1/users/*` — Admin-only CRUD (no public self-registration).
  - Audit/ownership FKs across `responders`, `messages`, `advisory_templates`, `incident_reports`, and `incident_notes`.

| Column | Type | Constraints | Purpose |
| --- | --- | --- | --- |
| `id` | `UUID` | `PK` | Unique user identifier. |
| `username` | `TEXT` | `NOT NULL`, `UNIQUE` | Login handle (e.g., `admin`, `dispatcher`). |
| `full_name` | `TEXT` | `NOT NULL` | Display name shown in header and notes timeline. |
| `password_hash` | `TEXT` | `NOT NULL` | Argon2id password hash (never returned by API). |
| `role` | `TEXT` | `NOT NULL`, `CHECK IN ('admin','dispatcher')` | Enforces server-side RBAC (`B4`) and UI visibility (`F5`). |
| `is_active` | `BOOLEAN` | `NOT NULL`, `DEFAULT true` | Allows soft-disabling an account without breaking historical audit FKs. |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL`, `DEFAULT now()` | UTC account creation time. |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL`, `DEFAULT now()` | UTC last update time. |

---

### 2. `barangays`
- **What it stores:** All 24 official PSGC San Fernando, Bukidnon barangay boundary polygons (`MULTIPOLYGON`) and centroids (`POINT`).
- **When it is used:**
  - Seeded from `backend/data/san-fernando-barangays.geojson` (`D2`).
  - Automatic PostGIS `ST_Contains(boundary, point)` lookup whenever an incoming RF `[IR]`/`[BCN]` or manual incident has GPS coordinates.
  - Map View (`/map`) barangay polygon overlay & incident density heatmap; Admin CRUD (`/api/v1/barangays`).

| Column | Type | Constraints | Purpose |
| --- | --- | --- | --- |
| `id` | `BIGINT` | `PK`, identity | Surrogate integer key. |
| `psgc_code` | `TEXT` | `UNIQUE`, `NULL` | Official Philippine Standard Geographic Code (`adm4_psgc`). |
| `name` | `TEXT` | `NOT NULL`, `UNIQUE` | Official barangay name (e.g., `Halapitan`). |
| `area_km2` | `DOUBLE PRECISION` | `NULL` | Optional computed/recorded barangay area in km². |
| `boundary` | `GEOMETRY(MultiPolygon, 4326)` | `NOT NULL`, **GiST index** | WGS84 polygon used by `ST_Contains` and Leaflet GeoJSON rendering. |
| `centroid` | `GEOGRAPHY(Point, 4326)` | `NOT NULL`, **GiST index** | Center point for map labels and fallback distance calculations. |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL`, `DEFAULT now()` | UTC creation timestamp. |

---

### 3. `incident_types`
- **What it stores:** Official emergency categories used on the Web App and distributed offline to mobile phones via the `S247:1` Onboarding & Shared Catalog Sync QRs.
- **When it is used:**
  - Seeded with the 5 baseline `is_system = true` defaults (`Fire`, `Flood`, `Vehicular Accident`, `Medical`, `Landslide`).
  - Matched case-insensitively on incoming `[IR|<SENDER>|<TYPE_NAME>|<RPT_ID>]` RF packets (including legacy `FRE`/`FLD`/`VEH`/`MED`/`LND` aliases).
  - Admin creates/edits/soft-deactivates custom types (or hard-deletes unused custom types) via `/api/v1/incident-types`; every write increments `system_settings.catalog_version`.

| Column | Type | Constraints | Purpose |
| --- | --- | --- | --- |
| `id` | `BIGINT` | `PK`, identity | Surrogate integer key. |
| `name` | `TEXT` | `NOT NULL`, `UNIQUE` | 1–24 printable ASCII chars (no `\|`, `[`, `]`), **immutable once created**; travels directly on the RF wire. |
| `description` | `TEXT` | `NULL` | Operational guidance/description for dispatchers. |
| `color_hex` | `TEXT` | `NOT NULL` | Badge/marker color (e.g., `#DC2626` red for Fire). |
| `is_system` | `BOOLEAN` | `NOT NULL`, `DEFAULT false` | `true` for the 5 baseline defaults — protects them from deletion or deactivation (`422`). |
| `is_active` | `BOOLEAN` | `NOT NULL`, `DEFAULT true` | `false` hides a retired custom type from pickers while preserving historical reports. |

---

### 4. `responders`
- **What it stores:** Registry of field responder units (firefighters, medics, rescue teams) identified by their RF call sign.
- **When it is used:**
  - Admin onboards responders (`POST /api/v1/responders`) and generates their printable **Personal Onboarding QR** (`GET /api/v1/responders/{id}/onboarding-qr`).
  - Incoming `S247` RF packets (`[BCN]`, `[QM]`, `[IR]`) match `call_sign` (UPPERCASE trimmed): unknown call signs auto-insert with `is_registered = false` (**Unregistered Call Sign** badge); deactivated units (`is_active = false`) still ingest with an **Inactive Responder** warning badge.
  - PostGIS `ST_Distance` Nearest Active Responders queries filter strictly to `is_active = true`.

| Column | Type | Constraints | Purpose |
| --- | --- | --- | --- |
| `id` | `UUID` | `PK` | Unique responder identifier. |
| `call_sign` | `TEXT` | `NOT NULL`, `UNIQUE` | 1–24 chars, normalized UPPERCASE trimmed (e.g., `FIRE-01`), **immutable once created**. |
| `display_name` | `TEXT` | `NULL` | Human-readable responder/team name (kept off open RF for privacy). |
| `team_type` | `TEXT` | `NOT NULL`, `DEFAULT 'General'` | Unit specialization (`Fire`, `Rescue`, `Medical`, `General`). |
| `assigned_barangay_id` | `BIGINT` | `FK -> barangays.id` (`SET NULL`), `NULL` | Primary home/patrol barangay (embedded in Personal Onboarding QR). |
| `is_registered` | `BOOLEAN` | `NOT NULL`, `DEFAULT true` | `false` for auto-discovered RF call signs awaiting Admin approval. |
| `is_active` | `BOOLEAN` | `NOT NULL`, `DEFAULT true` | `false` excludes unit from dispatch pickers and flags incoming RF as Inactive. |
| `onboarded_by_user_id` | `UUID` | `FK -> users.id` (`SET NULL`), `NULL` | Admin who onboarded or approved the responder. |
| `last_seen_at` | `TIMESTAMPTZ` | `NULL` | Timestamp of most recent decoded RF packet (`[BCN]`, `[QM]`, `[IR]`). |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL`, `DEFAULT now()` | UTC creation timestamp. |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL`, `DEFAULT now()` | UTC last update timestamp. |

---

### 5. `messages`
- **What it stores:** Complete log of two-way APRS RF packets — both incoming decoded packets (`[BCN]`, `[QM]`, `[IR]`) and outgoing Command Center broadcasts/dispatches (`[QM]`).
- **When it is used:**
  - `POST /api/v1/rf/audio-ingest` — Persists every decoded `S247` packet (after ~15 s echo dedup on `[QM]`/`[BCN]`).
  - `POST /api/v1/messages` & `POST /api/v1/messages/{id}/resend` — Persists outgoing broadcasts; stays safely `queued` if `rf-gateway` is offline (`T3`).
  - `POST /api/v1/incident-reports/{id}/dispatch` — Logs the optional `DISPATCH <CALL_SIGN>: ...` Quick Message.
  - Broadcast Messaging feed (`/messaging`).

| Column | Type | Constraints | Purpose |
| --- | --- | --- | --- |
| `id` | `UUID` | `PK` | Unique message identifier. |
| `direction` | `TEXT` | `NOT NULL`, `CHECK IN ('incoming','outgoing')` | Distinguishes RF RX vs. Command Center TX. |
| `sender_responder_id` | `UUID` | `FK -> responders.id` (`SET NULL`), `NULL` | Populated for `incoming` RF packets from field units. |
| `sender_user_id` | `UUID` | `FK -> users.id` (`SET NULL`), `NULL` | Populated for `outgoing` messages sent by a web operator. |
| `body` | `TEXT` | `NOT NULL` | Message/report text body (or beacon summary). |
| `raw_tnc2` | `TEXT` | `NULL` | Full TNC2 packet string (`S247>APRS:...`) for diagnostics/auditing. |
| `decoded_payload` | `JSONB` | `NULL` | Structured Layer 4 payload metadata (`kind`, `sender`, `report_id`, etc.). |
| `location` | `GEOGRAPHY(Point, 4326)` | `NULL`, **GiST index** | Embedded GPS coordinates (HQ, Map Pin, or responder fix; `NULL` for `:ALL` fallback). |
| `transmission_status` | `TEXT` | `NOT NULL`, `CHECK IN ('received','queued','preparing','sending','audio_complete','failed','canceled')` | Honest local TX execution state (no RF ACKs) or `'received'` for RX. |
| `sent_at` | `TIMESTAMPTZ` | `NULL` | UTC timestamp when outgoing audio TX completed. |
| `received_at` | `TIMESTAMPTZ` | `NULL` | UTC timestamp when incoming RF packet was decoded. |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL`, `DEFAULT now()` | UTC record insertion timestamp. |

#### Transmission Statuses (`transmission_status`)

| Status | Direction | Plain-English Meaning |
| --- | --- | --- |
| `received` | Incoming (RX) | Decoded over RF from a field responder (`[BCN]`, `[QM]`, or `[IR]`) and persisted in PostgreSQL. |
| `queued` | Outgoing (TX) | Saved safely in the database waiting for modulation/playback (also used when `rf-gateway` is offline so nothing is lost). |
| `preparing` | Outgoing (TX) | Building the AX.25 frame and modulating 48 kHz Bell 202 AFSK WAV audio. |
| `sending` | Outgoing (TX) | AFSK audio is actively playing out of the speaker/radio (mic bridge auto-muted to prevent self-echo). |
| `audio_complete` | Outgoing (TX) | Audio playback finished cleanly on the transmitting device. |
| `failed` | Outgoing (TX) | Modulation or audio playback errored out (exposes a prominent **Resend** action). |
| `canceled` | Outgoing (TX) | Operator canceled a queued/pending transmission before audio playback. |

- **Honest Fire-and-Forget Radio Model:** Open VHF/UHF APRS has no RF delivery receipts, so outgoing sends end at `audio_complete` rather than claiming `"delivered"`, pairing cleanly with **Retransmit** retries tracked in `message_transmission_attempts`.
- **ITSD 85 `T3` Graceful Fallback:** When `rf-gateway` is offline, outgoing broadcasts persist safely as `queued` instead of crashing or losing operator input, ready for one-click **Resend** once `rf-gateway` recovers.

---

### 6. `message_transmission_attempts`
- **What it stores:** Individual audio modulation/playback attempts for each outgoing message (supports initial send + multiple **Resend / Retransmit** actions).
- **When it is used:**
  - `POST /api/v1/messages` — Inserts `attempt_number = 1` (`audio_complete` or `failed`/`queued` if `rf-gateway` is offline).
  - `POST /api/v1/messages/{id}/resend` — Appends `attempt_number = N + 1`.
  - `GET /api/v1/messages/{id}` — Shows full TX attempt history in UI.

| Column | Type | Constraints | Purpose |
| --- | --- | --- | --- |
| `id` | `BIGINT` | `PK`, identity | Surrogate integer key. |
| `message_id` | `UUID` | `NOT NULL`, `FK -> messages.id` (`CASCADE`) | Parent outgoing message. |
| `attempt_number` | `INT` | `NOT NULL`, `CHECK (> 0)`, `UNIQUE(message_id, attempt_number)` | Sequential attempt counter (`1`, `2`, `3`...). |
| `status` | `TEXT` | `NOT NULL` | Outcome of this attempt (`queued`, `sending`, `audio_complete`, `failed`, `canceled`). |
| `result_details` | `TEXT` | `NULL` | Diagnostic detail (e.g., WAV duration or `rf-gateway` unreachable error). |
| `attempted_at` | `TIMESTAMPTZ` | `NOT NULL`, `DEFAULT now()` | UTC timestamp of this TX attempt. |

---

### 7. `responder_locations`
- **What it stores:** Historical GPS breadcrumb points from incoming `[BCN]` Location Beacons (and optionally GPS-tagged packets) for every responder.
- **When it is used:**
  - `POST /api/v1/rf/audio-ingest` — Appends a new point whenever a GPS `[BCN]` arrives and auto-resolves `barangay_id` via PostGIS `ST_Contains`.
  - `GET /api/v1/responders/tracking` & `GET /api/v1/responders/{id}/locations` — Powers live markers & polyline trails on Map View and Responder Detail.
  - `GET /api/v1/incident-reports/{id}/nearest-responders` — Uses each active responder's latest point for PostGIS `ST_Distance` ranking.

| Column | Type | Constraints | Purpose |
| --- | --- | --- | --- |
| `id` | `BIGINT` | `PK`, identity | Surrogate integer key. |
| `responder_id` | `UUID` | `NOT NULL`, `FK -> responders.id` (`CASCADE`) | Responder who transmitted this beacon. |
| `barangay_id` | `BIGINT` | `FK -> barangays.id` (`SET NULL`), `NULL` | Auto-resolved via PostGIS `ST_Contains`. |
| `received_message_id` | `UUID` | `FK -> messages.id` (`SET NULL`), `NULL` | Links back to the raw incoming `[BCN]` message row. |
| `location` | `GEOGRAPHY(Point, 4326)` | `NOT NULL`, **GiST index** | WGS84 GPS coordinates for `ST_Distance` and Leaflet trails. |
| `recorded_at` | `TIMESTAMPTZ` | `NOT NULL`, **Index `(responder_id, recorded_at DESC)`** | GPS fix timestamp from the APRS packet (or receive time fallback). |
| `received_at` | `TIMESTAMPTZ` | `NOT NULL`, `DEFAULT now()` | UTC server ingest timestamp. |

---

### 8. `advisory_templates`
- **What it stores:** Reusable, pre-approved `≤ 175`-character HQ → Field broadcast templates (Web-only; not embedded in mobile QRs).
- **When it is used:**
  - `/api/v1/advisory-templates/*` — Full CRUD (`admin` + `dispatcher` can create/edit; `DELETE` is `admin`-only).
  - Messaging Composer (`/messaging`) — Lets dispatchers populate standardized emergency advisories in one click.

| Column | Type | Constraints | Purpose |
| --- | --- | --- | --- |
| `id` | `UUID` | `PK` | Unique template identifier. |
| `title` | `TEXT` | `NOT NULL`, `UNIQUE` | Short template label (e.g., `Flood Evacuation Advisory`). |
| `category` | `TEXT` | `NOT NULL` | Grouping tag (e.g., `Weather`, `Evacuation`, `Dispatch`, `General`). |
| `body` | `TEXT` | `NOT NULL` | Reusable single-line ASCII text (`≤ 175` chars). |
| `created_by_user_id` | `UUID` | `FK -> users.id` (`SET NULL`), `NULL` | Web user who authored the template. |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL`, `DEFAULT now()` | UTC creation timestamp. |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL`, `DEFAULT now()` | UTC last update timestamp. |

---

### 9. `incident_reports`
- **What it stores:** Core emergency incident records — created automatically from incoming `[IR]` RF packets or manually by a web operator.
- **When it is used:**
  - `POST /api/v1/rf/audio-ingest` — Idempotent upsert by `(responder_id, report_code)` so retransmits never duplicate or crash; auto-resolves `barangay_id` via `ST_Contains` and matches `incident_type_id` (leaving `NULL` + `raw_incident_type_name` for unlisted/field `"Other"` types).
  - `/api/v1/incident-reports/*` — Full lifecycle (`open → verified → dispatched → resolved` \| `dismissed`), Simple Dispatch (`POST /{id}/dispatch`), PostGIS nearest responders (`GET /{id}/nearest-responders`), Dashboard KPIs, Map markers/heatmap, and CSV/XLSX/PDF exports.

| Column | Type | Constraints | Purpose |
| --- | --- | --- | --- |
| `id` | `UUID` | `PK` | Unique incident report identifier. |
| `report_code` | `TEXT` | `NOT NULL`, `UNIQUE(responder_id, report_code)` + partial `UNIQUE(report_code) WHERE responder_id IS NULL` | Compact report code (e.g., `RPT-4A9K2M`). Scoped per responder for RF idempotency + globally unique for manual logs. |
| `source_message_id` | `UUID` | `UNIQUE`, `FK -> messages.id` (`SET NULL`), `NULL` | Links back to the originating incoming `[IR]` message (1-to-1). |
| `incident_type_id` | `BIGINT` | `FK -> incident_types.id` (`SET NULL`), `NULL` | Matched official incident type (`NULL` if incoming RF type was unlisted). |
| `raw_incident_type_name` | `TEXT` | `NULL` | Original `<TYPE_NAME>` from RF (e.g., `"Sinkhole"`, `"Hotdog"`) preserved even if `incident_type_id IS NULL` or later reclassified. |
| `responder_id` | `UUID` | `FK -> responders.id` (`SET NULL`), `NULL` | Reporting field unit (for `rf_aprs` reports). |
| `assigned_responder_id` | `UUID` | `FK -> responders.id` (`SET NULL`), `NULL` | Dispatched field unit assigned via Simple Dispatch. |
| `created_by_user_id` | `UUID` | `FK -> users.id` (`SET NULL`), `NULL` | Web operator who logged a `manual` report. |
| `barangay_id` | `BIGINT` | `FK -> barangays.id` (`SET NULL`), `NULL` | Auto-resolved via PostGIS `ST_Contains(barangays.boundary, location)`. |
| `location` | `GEOGRAPHY(Point, 4326)` | `NULL`, **GiST index** | Incident GPS coordinates (nullable for `:ALL` no-GPS RF fallback). |
| `location_description` | `TEXT` | `NULL` | Optional human landmark (e.g., `Near Halapitan Public Market`). |
| `details` | `TEXT` | `NOT NULL` | Incident description text (`≤ 155` chars from RF; longer allowed for manual logs). |
| `status` | `TEXT` | `NOT NULL`, `DEFAULT 'open'`, `CHECK IN ('open','verified','dispatched','resolved','dismissed')` | Lifecycle state (`dismissed` separates false alarms/pranks from `resolved` emergencies). |
| `source` | `TEXT` | `NOT NULL`, `CHECK IN ('rf_aprs','manual')` | Distinguishes RF-received vs. manually entered incidents (`T6`). |
| `reported_at` | `TIMESTAMPTZ` | `NOT NULL` | UTC timestamp when incident was originally reported. |
| `verified_at` | `TIMESTAMPTZ` | `NULL` | UTC timestamp when status transitioned to `verified`. |
| `dispatched_at` | `TIMESTAMPTZ` | `NULL` | UTC timestamp when a responder was dispatched. |
| `resolved_at` | `TIMESTAMPTZ` | `NULL` | UTC timestamp when incident was resolved. |
| `dismissed_at` | `TIMESTAMPTZ` | `NULL` | UTC timestamp when a false alarm/prank was dismissed. |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL`, `DEFAULT now()` | UTC DB creation timestamp. |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL`, `DEFAULT now()` | UTC last update timestamp. |

#### Incident Lifecycle Statuses (`status`)

| Status | Timestamp Column | Plain-English Meaning |
| --- | --- | --- |
| `open` | `reported_at` | Initial state for newly ingested RF `[IR]` reports (flagged as unverified RF) or newly logged manual incidents awaiting dispatcher review. |
| `verified` | `verified_at` | Dispatcher has confirmed the report is a legitimate emergency (e.g., via voice radio check or responder cross-check). |
| `dispatched` | `dispatched_at` | A rescue unit (`assigned_responder_id`) has been assigned via Simple Dispatch (optionally broadcasting `DISPATCH <CALL_SIGN>: ...` over APRS). |
| `resolved` | `resolved_at` | Emergency response is complete and the incident is closed. |
| `dismissed` | `dismissed_at` | False alarm, accidental test packet, or prank/junk RF report (e.g., unlisted `"Hotdog"`) closed without counting as a real resolved emergency. |

- **Human-in-the-Loop RF Verification (`T6`):** Incoming RF `[IR]` reports always start as `open` with an explicit unverified-RF disclaimer badge until a Dispatcher verifies and dispatches a unit, preventing unauthenticated open-radio packets from triggering blind deployments.
- **Clean False-Alarm Separation (`dismissed` vs. `resolved`):** Separating `dismissed` from `resolved` keeps LDRRMO emergency response KPIs and barangay heatmaps accurate while still letting `admin` permanently `DELETE` spam if needed.

---

### 10. `incident_notes`
- **What it stores:** Chronological operational log entries attached to an incident report — both operator-typed notes and automatic RF `ACK <RPT_CODE>` dispatch acknowledgments.
- **When it is used:**
  - `GET` / `POST /api/v1/incident-reports/{id}/notes` — Dispatcher/Admin operational updates.
  - `POST /api/v1/rf/audio-ingest` — Auto-appends a note (with `user_id = NULL`) when a responder sends `[QM|<CALL_SIGN>]ACK <RPT_CODE> En route`.

| Column | Type | Constraints | Purpose |
| --- | --- | --- | --- |
| `id` | `UUID` | `PK` | Unique note identifier. |
| `incident_report_id` | `UUID` | `NOT NULL`, `FK -> incident_reports.id` (`CASCADE`) | Parent incident report. |
| `user_id` | `UUID` | `FK -> users.id` (`SET NULL`), `NULL` | Authoring web user (`NULL` for automated RF `ACK` notes). |
| `note` | `TEXT` | `NOT NULL` | Timestamped operational log text. |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL`, `DEFAULT now()` | UTC creation timestamp. |

---

### 11. `system_settings`
- **What it stores:** Singleton key-value operational settings (`JSONB` values) controlling HQ defaults, radio timing, and offline QR catalog versioning.
- **When it is used:**
  - `GET` / `PATCH /api/v1/settings` — Admin configures HQ coordinates (`7.9186, 125.3286`), `tx_delay_ms` (`600`), and `beacon_interval_sec` (`300`). *(AX.25 network source stays fixed to `"S247"` in protocol code.)*
  - `GET /api/v1/settings/catalog-qr` & `GET /api/v1/responders/{id}/onboarding-qr` — Reads `catalog_version`, `tx_delay_ms`, and `beacon_interval_sec` to build `S247:1` QR payloads.
  - Every `incident_types` or radio-timing write atomically increments `catalog_version` (`1 → 2 → 3...`).

| Column | Type | Constraints | Purpose |
| --- | --- | --- | --- |
| `key` | `TEXT` | `PK` | Setting key (`hq_latitude`, `hq_longitude`, `tx_delay_ms`, `beacon_interval_sec`, `catalog_version`). |
| `value` | `JSONB` | `NOT NULL` | Typed JSON setting value (number, string, or object). |
