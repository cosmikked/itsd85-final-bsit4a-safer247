# SAFER 247 — User Flows & System Flows (Simplified v1.0)

> **Spec:** [PRD.md](../PRD.md) §4.0 is the source of truth; this file adds sequence diagrams for defense Q&A.
> **Core loop:** **Report → Assign → Track → Close**

## Actors

| Actor | Where | Identity on the wire |
| --- | --- | --- |
| `responder` | Android app (`../mobile/`) | call sign, e.g. `FIRE-01` |
| Command Center (HQ) | Web app | always `S247` |
| `dispatcher` / `admin` | Web app | web login (never on the wire) |

---

## F0 — Onboarding

```text
admin (web)                          responder (phone)
   │ Responders → + Onboard                │
   │ (FIRE-01, Juan, Fire)                 │
   │ → POST /responders (201)              │
   │ → GET /responders/{id}/onboarding-qr  │
   │ → print QR card ───────────────────▶  │ first launch → scan QR
   │   S247:1:{"t":"onboard",              │ → call sign locked → Feed
   │    "r":{"cs","dn","tm"}}              │
   │                                       │
   │  FALLBACK: no QR                      │ "Enter call sign manually"
   │ ◀── first packet appears as           │ → warning: Unregistered at HQ
   │     [Unregistered] → admin Approve    │
```

## F1 — Report

```text
phone                         air              web (laptop)                    backend / DB
  │ REPORT → tile (or Other)                       │                                │
  │ describe, GPS auto                             │                                │
  │ SEND → [IR|FIRE-01|Landslide|RPT-4A9K2M]desc   │                                │
  │ ══ AFSK 1200 baud ═══════════════════════════▶ │ mic (48 kHz, EC/NS/AGC off)    │
  │                                                │ POST /rf/audio-ingest ───────▶ │ rf-gateway decode
  │                                                │                                │ source == S247? else drop
  │                                                │                                │ responder lookup / auto-create
  │                                                │                                │ type match (case-insens.)
  │                                                │                                │ ST_Contains → barangay
  │                                                │                                │ upsert (responder, report_code)
  │                                                │ ◀── SSE /rf/events ─────────── │ incident_reports (open)
  │                                                │ toast + list + map refresh     │
```

Manual entry (HQ): Incidents → New → type + map pin + details → `POST /incident-reports` → same `open` state.

## F2 — Assign

```text
dispatcher (web)                                   backend                      phone (FIRE-01)
  │ open Incident Detail                             │                               │
  │ GET /incident-reports/{id}/nearest-responders ─▶ │ ST_Distance, is_active only   │
  │ ◀── ranked list (+ "On RPT-x" if busy)           │                               │
  │ pick FIRE-01, [✓ Also send over radio]           │                               │
  │ POST /incident-reports/{id}/dispatch ──────────▶ │ assigned = FIRE-01            │
  │                                                  │ status = dispatched (now)     │
  │ ◀── 200 + WAV (if radio checked)                 │ message queued→sending        │
  │ play WAV (mic muted + 500 ms)  ══ [QM|S247]DISPATCH FIRE-01: Landslide at … ══▶ │ pinned DISPATCH card
  │                                                  │                               │ + notification
  │                                                  │ ◀══ [QM|FIRE-01]ACK RPT-… En route (optional 1-tap)
  │ ◀── SSE: note "FIRE-01 ACK — En route"           │ incident_notes                │
```

- ACK is **optional**; a voice-radio confirmation needs no action.
- **Reassign** while `dispatched`: pick another responder → new DISPATCH + note `Reassigned A → B`.
- **Dismiss** (false alarm) is available from `open` or `dispatched`.

## F3 — Track

```text
phone                              web / backend
  │ Beacon → "Beacon my position now"      (one shot)
  │ or "Repeat every 5 min" for 15/30/60 min, then auto-off
  │ [BCN|FIRE-01] + GPS ══════════════▶ audio-ingest → echo dedup (15 s)
  │ (listens between beacons;          → responder_locations + ST_Contains
  │  deaf only ~4 s while sending)     → responders.last_seen_at
  │                                    → SSE → Map: pin + 2 h trail, nearest ranking
```

## F4 — Close

```text
dispatcher: Incident Detail → Resolve (status = resolved, resolved_at)
            or Dismiss (status = dismissed)  → notes timeline preserved
phone:      never told (no new wire tag); sees only DISPATCH/broadcast QMs
```

## Status Machine

```text
        ┌──────────── dismiss ─────────────┐
        │                                  ▼
 [open] ─┴─ dispatch ─▶ [dispatched] ─ resolve ─▶ [resolved]
                         │  ▲                │
                         └──┘ reassign       └─ dismiss ─▶ [dismissed]
```

## Gateway Down (T3)

```text
rf-gateway stopped → red "RF Gateway Offline" banner
POST /messages or /dispatch → message saved status=queued (no crash)
rf-gateway back → Resend → queued → sending → audio_complete
```

## Packet Safety Rules (RX)

| Case | Behaviour |
| --- | --- |
| AX.25 source ≠ `S247` | Dropped before DB |
| Unknown call sign | Packet saved; responder auto-created `is_registered=false` (amber badge) |
| Deactivated responder | Packet saved; no badge; excluded from nearest/assign pickers |
| Unknown incident type | `incident_type_id = NULL`, raw name kept, badge `Unlisted: <name>` |
| Retransmitted `[IR]` | Upsert on `(responder_id, report_code)` — no duplicate |
| Identical `[QM]`/`[BCN]` within ~15 s | Suppressed as echo |
