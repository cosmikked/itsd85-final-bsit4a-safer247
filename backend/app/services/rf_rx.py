"""Incoming APRS RF packet classification, deduplication, and PostGIS persistence (T1, T6)."""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from datetime import UTC, datetime, timedelta
from typing import Any

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.services.gis import resolve_barangay_by_point
from app.db.models import (
    IncidentNote,
    IncidentReport,
    IncidentType,
    Message,
    Responder,
    ResponderLocation,
)
from app.radio import (
    AprsRx,
    BeaconPayload,
    IncidentReportPayload,
    QuickMessagePayload,
    Safer247Packet,
)
from app.services.rf_events import rf_event_broker

# Suppress identical [BCN]/[QM] repeater or audio-chunk echoes arriving within 15 seconds.
ECHO_DEDUP_WINDOW_SECONDS = 15

# Convention-based mobile 1-tap ACK format: `ACK <RPT_CODE> [optional status note]`.
_ACK_BODY_RE = re.compile(r"^ACK\s+([A-Z0-9-]+)\b(.*)$", re.IGNORECASE)


@dataclass
class RfIngestSummary:
    """Counters and live events produced from one `/audio-ingest` batch."""

    decoded_frames: int = 0
    ignored_non_s247: int = 0
    deduped_echoes: int = 0
    created_messages: int = 0
    created_beacons: int = 0
    created_incidents: int = 0
    deduped_incidents: int = 0
    auto_notes: int = 0
    events: list[dict[str, Any]] = field(default_factory=list)


def _parse_aprs_timestamp(ts_str: str | None, fallback: datetime) -> datetime:
    """Convert APRS `HHMMSSh` UTC string onto today's UTC date, or fall back to `fallback`."""
    if not ts_str or len(ts_str) < 6 or not ts_str[:6].isdigit():
        return fallback
    try:
        hh, mm, ss = int(ts_str[0:2]), int(ts_str[2:4]), int(ts_str[4:6])
        return fallback.replace(hour=hh, minute=mm, second=ss, microsecond=0)
    except ValueError:
        return fallback


def _get_or_create_responder(db: Session, raw_sender: str, now: datetime) -> Responder:
    """Lookup responder by UPPERCASE call sign; auto-create as Unregistered if unknown."""
    call_sign = raw_sender.strip().upper()
    responder = db.scalar(select(Responder).where(Responder.call_sign == call_sign))
    if responder is None:
        # Never drop an emergency packet from a new/unregistered volunteer phone (`US-05`).
        responder = Responder(
            call_sign=call_sign,
            display_name=None,
            team_type="General",
            is_registered=False,
            is_active=True,
        )
        db.add(responder)
        db.flush()

    responder.last_seen_at = now
    return responder


def _is_recent_echo(
    db: Session,
    responder_id: Any,
    kind: str,
    body: str,
    now: datetime,
) -> bool:
    """Check if an identical `[BCN]`/`[QM]` arrived from this responder within 15 seconds."""
    cutoff = now - timedelta(seconds=ECHO_DEDUP_WINDOW_SECONDS)
    recent_rows = db.scalars(
        select(Message).where(
            Message.direction == "incoming",
            Message.sender_responder_id == responder_id,
            Message.body == body,
            Message.received_at >= cutoff,
        )
    ).all()
    return any(
        isinstance(row.decoded_payload, dict) and row.decoded_payload.get("kind") == kind
        for row in recent_rows
    )


def _decode_frame_dict(rx: AprsRx, frame: dict[str, Any]) -> Safer247Packet | None:
    """Decode a Direwolf frame dict into a `Safer247Packet` (enforcing fixed `S247` source)."""
    ax25_hex = frame.get("ax25_hex")
    if isinstance(ax25_hex, str) and ax25_hex.strip():
        try:
            packet = rx.decode_ax25(bytes.fromhex(ax25_hex.strip()))
        except ValueError:
            packet = None
    else:
        packet = rx.classify_frame(
            str(frame.get("source_call", "")),
            str(frame.get("dest_call", "")),
            tuple(str(v) for v in (frame.get("digipeaters") or ())),
            str(frame.get("raw_info", "")),
        )
    return packet if isinstance(packet, Safer247Packet) else None


def ingest_ax25_frames(db: Session, frames: list[dict[str, Any]]) -> RfIngestSummary:
    """Classify decoded AX.25 frames, persist to PostGIS, and publish SSE live updates."""
    rx = AprsRx()
    summary = RfIngestSummary(decoded_frames=len(frames))
    pending_sse: list[tuple[str, dict[str, Any]]] = []
    now = datetime.now(UTC)

    for frame in frames:
        packet = _decode_frame_dict(rx, frame)
        if packet is None:
            # Frame came from outside the fixed `S247` network or lacked a valid SAFER tag.
            summary.ignored_non_s247 += 1
            continue

        payload = packet.payload
        responder = _get_or_create_responder(db, payload.sender, now)
        is_unregistered = not responder.is_registered
        is_inactive = not responder.is_active

        location_wkt: str | None = None
        resolved_barangay_id: int | None = None
        resolved_barangay_name: str | None = None
        lat: float | None = None
        lng: float | None = None
        if packet.location is not None:
            lat = packet.location.latitude
            lng = packet.location.longitude
            location_wkt = f"SRID=4326;POINT({lng:.6f} {lat:.6f})"
            matched_bg = resolve_barangay_by_point(db, lat, lng)
            if matched_bg is not None:
                resolved_barangay_id = matched_bg.id
                resolved_barangay_name = matched_bg.name

        recorded_at = _parse_aprs_timestamp(packet.timestamp, now)

        # Branch 1: `[BCN|<SENDER>]` Location Beacon
        if isinstance(payload, BeaconPayload):
            bcn_body = f"Beacon from {responder.call_sign}"
            if _is_recent_echo(db, responder.id, "beacon", bcn_body, now):
                summary.deduped_echoes += 1
                continue

            msg = Message(
                direction="incoming",
                sender_responder_id=responder.id,
                body=bcn_body,
                raw_tnc2=packet.tnc2,
                decoded_payload={"kind": "beacon", "sender": responder.call_sign},
                location=location_wkt,
                transmission_status="received",
                received_at=now,
            )
            db.add(msg)
            db.flush()
            summary.created_messages += 1

            if location_wkt is not None:
                db.add(
                    ResponderLocation(
                        responder_id=responder.id,
                        barangay_id=resolved_barangay_id,
                        received_message_id=msg.id,
                        location=location_wkt,
                        recorded_at=recorded_at,
                        received_at=now,
                    )
                )
                summary.created_beacons += 1

            event_data = {
                "kind": "beacon",
                "message_id": str(msg.id),
                "responder_id": str(responder.id),
                "call_sign": responder.call_sign,
                "is_unregistered": is_unregistered,
                "is_inactive": is_inactive,
                "lat": lat,
                "lng": lng,
                "barangay_name": resolved_barangay_name,
                "recorded_at": recorded_at.isoformat(),
            }
            summary.events.append(event_data)
            pending_sse.append(("beacon_received", event_data))

        # Branch 2: `[QM|<SENDER>]<TEXT>` Quick Message (including `ACK <RPT_CODE>`)
        elif isinstance(payload, QuickMessagePayload):
            if _is_recent_echo(db, responder.id, "quick_message", payload.message, now):
                summary.deduped_echoes += 1
                continue

            msg = Message(
                direction="incoming",
                sender_responder_id=responder.id,
                body=payload.message,
                raw_tnc2=packet.tnc2,
                decoded_payload={
                    "kind": "quick_message",
                    "sender": responder.call_sign,
                    "message": payload.message,
                },
                location=location_wkt,
                transmission_status="received",
                received_at=now,
            )
            db.add(msg)
            db.flush()
            summary.created_messages += 1

            # Convention-based closed-loop dispatch ACK: `ACK RPT-4A9K2M En route`.
            ack_incident_id: str | None = None
            ack_match = _ACK_BODY_RE.match(payload.message.strip())
            if ack_match is not None:
                rpt_code = ack_match.group(1).upper()
                matched_inc = db.scalar(
                    select(IncidentReport)
                    .where(func.upper(IncidentReport.report_code) == rpt_code)
                    .order_by(IncidentReport.reported_at.desc())
                    .limit(1)
                )
                if matched_inc is not None:
                    db.add(
                        IncidentNote(
                            incident_report_id=matched_inc.id,
                            user_id=None,
                            note=f"[RF ACK from {responder.call_sign}] {payload.message}",
                        )
                    )
                    summary.auto_notes += 1
                    ack_incident_id = str(matched_inc.id)

            event_data = {
                "kind": "quick_message",
                "message_id": str(msg.id),
                "responder_id": str(responder.id),
                "call_sign": responder.call_sign,
                "body": payload.message,
                "is_unregistered": is_unregistered,
                "is_inactive": is_inactive,
                "ack_incident_id": ack_incident_id,
                "lat": lat,
                "lng": lng,
                "barangay_name": resolved_barangay_name,
            }
            summary.events.append(event_data)
            pending_sse.append(("message_received", event_data))

        # Branch 3: `[IR|<SENDER>|<TYPE_NAME>|<RPT_ID>]<DESC>` Incident Report
        elif isinstance(payload, IncidentReportPayload):
            report_code = payload.report_id.strip().upper()
            raw_type_name = str(payload.incident_type).strip()

            # Idempotent deduplication by `(responder_id, report_code)` so Retransmit
            # near HQ or over-the-air retries never create duplicate incident reports.
            existing_inc = db.scalar(
                select(IncidentReport).where(
                    IncidentReport.responder_id == responder.id,
                    func.upper(IncidentReport.report_code) == report_code,
                )
            )
            if existing_inc is not None:
                summary.deduped_incidents += 1
                continue

            msg = Message(
                direction="incoming",
                sender_responder_id=responder.id,
                body=payload.description,
                raw_tnc2=packet.tnc2,
                decoded_payload={
                    "kind": "incident_report",
                    "sender": responder.call_sign,
                    "incident_type": raw_type_name,
                    "report_id": report_code,
                },
                location=location_wkt,
                transmission_status="received",
                received_at=now,
            )
            db.add(msg)
            db.flush()
            summary.created_messages += 1

            # Match official `incident_types` case-insensitively; never auto-insert unknown
            # names so prank/junk packets cannot pollute the curated catalog.
            matched_type = db.scalar(
                select(IncidentType).where(func.lower(IncidentType.name) == raw_type_name.lower())
            )
            is_unlisted_type = matched_type is None

            report = IncidentReport(
                report_code=report_code,
                source_message_id=msg.id,
                incident_type_id=matched_type.id if matched_type is not None else None,
                raw_incident_type_name=raw_type_name,
                responder_id=responder.id,
                barangay_id=resolved_barangay_id,
                location=location_wkt,
                details=payload.description,
                status="open",
                source="rf_aprs",
                reported_at=recorded_at,
            )
            db.add(report)
            db.flush()
            summary.created_incidents += 1

            event_data = {
                "kind": "incident_report",
                "incident_id": str(report.id),
                "report_code": report_code,
                "message_id": str(msg.id),
                "responder_id": str(responder.id),
                "call_sign": responder.call_sign,
                "incident_type_name": (
                    matched_type.name if matched_type is not None else raw_type_name
                ),
                "is_unlisted_type": is_unlisted_type,
                "is_unregistered": is_unregistered,
                "is_inactive": is_inactive,
                "lat": lat,
                "lng": lng,
                "barangay_name": resolved_barangay_name,
            }
            summary.events.append(event_data)
            pending_sse.append(("incident_received", event_data))

    # Single atomic commit across all decoded packets in this batch before broadcasting SSE.
    db.commit()
    for event_type, event_data in pending_sse:
        rf_event_broker.publish(event_type, event_data)

    return summary
