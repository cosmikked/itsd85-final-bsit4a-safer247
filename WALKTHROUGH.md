# SAFER 247 — Live System Walkthrough Guide

> **Purpose:** Step-by-step presenter script for demonstrating **SAFER 247 (ITSD 85 Edition)** end-to-end — covering the Web Command Center, Android Responder App, APRS RF Gateway (Direwolf), and PostGIS GIS engine.
> **Target Duration:** ~12–15 minutes
> **Core Operational Loop:** **Onboard → Report → Assign → Track → Close**
> **Prerequisites:** Follow [SETUP_GUIDE.md](./SETUP_GUIDE.md) first so the stack is running and seeded.

---

## 0. Pre-Demo 2-Minute Checklist

- [ ] **Stack running & healthy:** Open `/api/health` → confirm `"database": "ok"` and `"rf_gateway": "ok"`.
- [ ] **Localhost + Domain ready:**
  - Main presenter browser tab: `http://localhost:8080` (**Mic Bridge ON** here only).
  - Optional proof tab / second device: `https://<your-domain>` (**Mic Bridge OFF** so audio is not ingested twice).
- [ ] **Audio / Radio check:** Laptop mic unmuted, speaker volume ~70%, phone volume ~80% (or handheld radios tuned to the same simplex channel).
- [ ] **Android app ready:** Installed on phone (`itsd85/mobile/`). Keep one fresh install (or reset in Setup → Scan a new card) if you want to demo QR onboarding live.
- [ ] **Demo accounts ready:** Know your seeded `admin` and `dispatcher` passwords from `.env`.

---

## 1. Deployment, Health & OpenAPI Docs *(1 min)*

1. Show the live public URL **`https://<your-domain>`** (highlight the HTTPS padlock via Cloudflare Tunnel + Caddy reverse proxy).
2. Open **`/api/health`** → show live status of `database` (PostgreSQL 17 + PostGIS) and `rf_gateway` (Linux Direwolf container).
3. Open **`/api/docs`** → scroll briefly through the OpenAPI 3 Swagger UI showing `/api/v1/*` REST resources.
4. *(If using localhost for rapid acoustic decoding, switch to `http://localhost:8080` now and keep the domain tab open on the side so panelists see live updates sync across both.)*

> **Talking point (`DP1–DP3`, `B7–B8`):** *"The entire stack runs in isolated Docker containers behind Caddy and a Cloudflare Tunnel—PostGIS and Direwolf are never exposed publicly. Because the mic bridge streams uncompressed 48 kHz audio every 500 ms, we ingest audio locally on localhost (mirroring an on-site MDRRMO base station) while the HTTPS domain updates live."*

---

## 2. Login, Security & Role-Based Access *(1.5 min)*

1. On **`/login`**, point out the SAFER 247 branding and submit a wrong password once → show the clean `401` inline error (mention Argon2 hashing, Pure JWT access/refresh tokens, and `429` brute-force login rate limiting).
2. Log in as **`dispatcher`**:
   - Point out the sidebar shows **Operations** and **Account** (`Settings` is read-only for dispatchers).
   - Notice the **Administration** section (`Users`, `Incident Types`) is hidden, and navigating directly to `/admin/users` is blocked (and enforced server-side with `403 Forbidden`).
3. Log out and log back in as **`admin`**:
   - Now **Administration** (`Users`, `Incident Types`) and admin controls (`+ Onboard Responder`, Delete buttons, editable HQ Settings) appear.

> **Talking point (`F5`, `B3–B4`, `Q4`):** *"There is no public sign-up or anonymous map. Every endpoint enforces JWT authentication and strict `admin` vs `dispatcher` permissions on the backend, not just in the UI."*

---

## 3. Operations Dashboard & Always-On Acoustic Mic Bridge *(1.5 min)*

1. On **`/` (Dashboard)**, show:
   - Live KPI cards (open/dispatched/resolved counts, active responders).
   - Incidents-over-time trend chart and breakdown by type / barangay.
   - Recent incident reports table.
2. Click the **Mic** toggle in the top header bar → grant microphone permission → show the green **`RF Listening`** indicator and live audio level meter.
3. Open **`/rf-gateway` (RF Gateway)**:
   - Show Direwolf + KISS status card and Mic Bridge diagnostics (raw 48 kHz PCM with echo cancellation, noise suppression, and auto-gain disabled so Bell 202 tones aren't corrupted).
   - *(Optional fallback demo)* Upload a sample APRS `.wav` in **WAV Tester** to prove pure-software Direwolf decoding even without speakers/radios.

> **Talking point (`T1–T2`, `F1`):** *"Zero DSP happens in the browser. The browser simply captures raw 48 kHz PCM and forwards it to FastAPI and the isolated Direwolf container (`rf-gateway`), which demodulates 1200-baud Bell 202 AFSK frames."*

---

## 4. Offline Responder Onboarding (QR Card → Android App) *(1.5 min)*

1. Go to **`/responders` (Field Responders)**.
2. Click **`+ Onboard Responder`**, enter a new call sign (e.g., `RESCUE-03`), display name, and team type → save (`201 Created`; call sign is normalized to UPPERCASE and immutable).
3. Click the **QR Code** button on that responder → show the printable **Personal Onboarding QR Card** (`S247:1` JSON payload, identity-only).
4. On the **Android phone**, open SAFER 247 (or go to `SETUP → Scan a new card`) and scan the QR code on screen:
   - The phone locks the responder's call sign **100% offline** (no internet, no API call from mobile).
5. Mention the fallback: if a responder has no printed card, they can tap **"No card? Enter call sign"** on the phone; when they transmit, HQ still accepts their packets (no dropped emergency traffic) and flags them with an amber **`Unregistered Call Sign`** badge until an admin clicks **Approve**.

> **Talking point (`F0`, `T6`):** *"Field phones never need internet or mobile data—not even during onboarding. Everything between the phone and Command Center stays offline."*

---

## 5. Core Loop — Report (Android → Radio/Audio → PostGIS → Live Web) *(2 min)*

1. On the **Android phone**, tap **`NEW REPORT`**:
   - Show the 6 tiles: the 5 baseline types (`Fire`, `Flood`, `Vehicular Accident`, `Medical`, `Landslide`) plus **`Other`** (free-text custom type).
   - Pick a type (e.g., `Landslide` or `Other` → `"Sinkhole"` to also show unlisted-type handling!), enter a short description, notice GPS attaches automatically, and tap **`SEND`**.
2. Hold the phone near the laptop mic (or transmit over two-way radio) as the Bell 202 AFSK burst plays:
   - Point out the wire packet format: `[IR|<CALLSIGN>|<TYPE>|<RPT_CODE>]<description>` with AX.25 source fixed to `S247`.
3. Watch the **Command Center** react live via **SSE (`/api/v1/rf/events`)**:
   - Toast notification / live feed refresh without manually reloading the page.
   - The new incident appears at the top of **`/incidents`** and **`/channels`** with:
     - Status **`open`**
     - Auto-detected **San Fernando barangay** computed by PostGIS **`ST_Contains`** from the GPS coordinates.
     - *(If you sent an unlisted custom type like `Sinkhole`)* An **`Unlisted: Sinkhole`** warning banner where the dispatcher can reclassify it or an admin can promote it into the catalog.

> **Talking point (`T1`, `D2`, `F1`):** *"If the same report is retransmitted over radio, the backend deduplicates it on `(responder_id, report_code)` so responders can retransmit safely without creating duplicate incidents."*

---

## 6. Core Loop — Assign & Two-Way Radio Dispatch *(2 min)*

1. Click the newly received incident to open **`/incidents/:id` (Incident Detail)**.
2. Point out:
   - The **`Unverified radio report`** banner (`T6` — reminding operators that open RF has no cryptographic auth).
   - The incident mini-map and **Nearest Active Responders** panel ranked by **PostGIS `ST_Distance`** (showing distance in km and `On RPT-...` if a unit is already busy on another dispatch).
3. Select the responder on your phone, keep **`Also send over radio`** checked, and click **`Dispatch`**:
   - Incident status immediately changes **`open → dispatched`**.
   - FastAPI asks `rf-gateway` to modulate a Bell 202 AFSK WAV (`[QM|S247]DISPATCH <CALLSIGN>: ...`).
   - The browser plays the WAV through the laptop speaker while **automatically muting the Mic Bridge + 500 ms tail** (half-duplex, preventing self-echo).
4. On the **Android phone**:
   - The phone decodes the dispatch, displays a **pinned DISPATCH card** at the top of the Feed, and fires a notification.
   - Tap the 1-tap **`EN ROUTE`** (ACK) button on the phone → plays `[QM|<CALLSIGN>]ACK <RPT_CODE> En route` back to HQ.
5. On the **Command Center**:
   - The **Operational Notes** timeline on `/incidents/:id` automatically appends the responder's radio ACK note in real time!
   - *(Optional)* Show **Reassign** (picking a different responder appends an automatic `Reassigned A → B` note).

> **Talking point (`F2`, `T2`):** *"Two-way communication works purely over audio/RF with half-duplex mic muting on the web console and 1-tap dispatch acknowledgement on the phone."*

---

## 7. Core Loop — Track (GPS Beacons & PostGIS Tactical Map) *(1.5 min)*

1. On the **Android phone**, open the **`BEACON`** tab:
   - Tap **"Beacon my position now"** (also show the 15/30/60-minute repeating 5-minute beacon option, which listens for dispatches between beacons).
   - Phone transmits `[BCN|<CALLSIGN>]` + GPS coordinates.
2. On the Command Center, open **`/map` (Map)**:
   - Show all **24 official San Fernando, Bukidnon barangay polygons** loaded from PostGIS.
   - Toggle / point out the layers: **Incident Markers**, **Live Responder Pins & Beacon Trails**, and **Barangay Incident Heatmap**.
   - Click a responder pin or open **`/responders/:id`** to view their breadcrumb GPS trail and last-seen barangay.

> **Talking point (`D2`, `F3`):** *"All 24 barangay geometries, markers, responder tracks, and spatial queries live inside our local PostGIS database—even without internet, every GIS layer and boundary remains operational."*

---

## 8. Core Loop — Close, Manual Entry & Reporting *(1 min)*

1. Return to **`/incidents/:id`**:
   - Add a manual operational note, then click **`Resolve`** (status `dispatched → resolved`, recording `resolved_at`) — or show **`Dismiss`** for false alarms.
2. Briefly open **`/incidents/new`** to show manual HQ logging (for phone/walk-in reports) with interactive Leaflet pin picker and live auto-barangay lookup.
3. Open **`/incidents` (Incidents)**:
   - Demonstrate server-side **search (`?q=`)**, **filters** (status, type, barangay), **column sorting**, and **pagination** (`B6`).
   - Click **Export** → show **CSV** and **PDF** report export.

---

## 9. Broadcast Channel & Advisory Templates *(1 min)*

1. Open **`/templates` (Templates)**: show the 4 seeded LDRRMO advisories (Flood Evacuation, Landslide Road Closure, Typhoon Standby, Medical Triage) and CRUD controls.
2. Open **`/channels` (Channel)**:
   - Pick a template (or type a message) in the composer — point out the **175-character APRS wire limit** counter and HQ/pin GPS option.
   - Click **Send** to play an all-units `[QM|S247]` broadcast; show **Resend / Retransmit** and transmission attempt history on any message.

---

## 10. Admin Controls, Responsiveness & `T3` Offline Resilience *(2 min)*

1. **`/admin/incident-types`:** Show that the **5 baseline RF incident types** (`Fire`, `Flood`, `Vehicular Accident`, `Medical`, `Landslide`) are system-protected (`is_system = true` — cannot be deleted), while admins can add custom types (`1–24` chars) and hard-delete only unused custom types.
2. **`/admin/users` & `/settings`:** Briefly show admin user management and HQ coordinates / radio TX delay settings (`AX.25` network source fixed to `S247`).
3. **Responsive check (`F4`):** Open DevTools device toolbar at **`360 px`** width (or show the domain on a smartphone) to prove clean mobile layout with zero horizontal overflow.
4. **`T3` Graceful Degradation Demo (RF Gateway Offline):**
   - In your terminal, stop the Direwolf container:
     ```powershell
     docker compose -p safer247 stop rf-gateway
     ```
   - Reload/watch **`/channels`** and **`/api/health`**:
     - `/api/health` reports `"rf_gateway": "offline"` while `"database": "ok"`.
     - The UI displays a clear red **`RF Gateway Offline`** banner (no crash!).
     - Send a broadcast message in `/channels` → it persists safely with status **`queued`**.
   - Bring the gateway back:
     ```powershell
     docker compose -p safer247 start rf-gateway
     ```
   - Click **Resend** on the queued message → it modulates and transmits cleanly.

---

## 11. Panelist Q&A Cheat Sheet

| Likely Question | Concise Answer |
| --- | --- |
| **Why is decoding faster on localhost than the public domain?** | The Mic Bridge uploads 48 KB of raw 48 kHz PCM every 500 ms. Internet upload jitter + Cloudflare Tunnel round-trips add lag; on-site MDRRMO deployment runs the radio receiver directly on LAN/localhost, while the HTTPS domain serves remote access and proves production deployment (`DP1–DP3`). |
| **How do report IDs stay unique when phones are offline with separate databases?** | Three safeguards: (1) Each phone generates `RPT-` + 6 characters via `SecureRandom` from a 36-char alphabet (`36^6 ≈ 2.18 billion` combinations, compact enough for the 256-byte APRS frame); (2) PostgreSQL enforces `UNIQUE(responder_id, report_code)` (with a UUID primary key), so even if two different responders somehow generated the same code, both reports are saved without conflict; (3) matching `(responder_id, report_code)` from the *same* responder intentionally deduplicates radio retransmissions. |
| **If the map fetches OpenStreetMap tiles online, why is this considered an offline system?** | Because **100% of mission-critical operations run offline**: mobile onboarding (QR), two-way RF messaging/reports/beacons (Bell 202 APRS via local Direwolf), and all PostGIS GIS data/queries (all 24 San Fernando barangay polygons, incident pins, responder trails, `ST_Contains`, `ST_Distance`). Only the optional OSM street backdrop fetches online; if internet drops during a typhoon, zero functionality breaks—barangay boundaries, pins, trails, and radio dispatch all keep working, and Leaflet's `{z}/{x}/{y}.png` URL can point to a local offline tile server with a one-line change. |
| **What prevents strangers on the radio from polluting the database?** | Non-`S247` AX.25 traffic is dropped before reaching the DB. Unknown `S247` call signs are quarantined with an amber **`Unregistered Call Sign`** badge, unlisted types are flagged **`Unlisted: <name>`** without polluting the catalog, and every RF incident carries an **`Unverified radio report`** notice (`T6`) because open amateur/VHF radio has no encryption/auth. |
| **Why Direwolf in a separate Docker container (`rf-gateway`)?** | It isolates the enabling technology (`T1–T3`) with zero host sound-card drivers, runs purely on 48 kHz PCM/WAV HTTP streams on Linux, stays unexposed outside Docker, and lets the web app degrade gracefully if the modem stops. |
| **Why no AI/ML or SSTV photo transmission?** | Intentionally excluded to keep scope disciplined and reliable on 1200-baud VHF APRS—our enabling technologies are strictly **APRS RF Signal Processing** and **PostGIS GIS**. |
| **How do you back up and restore the database (`D4`)?** | Via `pg_dump` / `psql` against the `db` PostGIS container (preserving all 11 tables, geometries, and spatial indexes). |
