"""Idempotent PostgreSQL 17 + PostGIS seed script for SAFER 247 (ITSD 85 Edition)."""

from __future__ import annotations

import json
from datetime import UTC, datetime, timedelta
from typing import Any

from argon2 import PasswordHasher
from sqlalchemy import func, select, text
from sqlalchemy.orm import Session

from app.core.config import BACKEND_ROOT, Settings, get_settings
from app.db.models import (
    AdvisoryTemplate,
    Barangay,
    IncidentNote,
    IncidentReport,
    IncidentType,
    Message,
    MessageTransmissionAttempt,
    Responder,
    ResponderLocation,
    SystemSetting,
    User,
)
from app.db.session import get_session_factory

GEOJSON_PATH = BACKEND_ROOT / "data" / "san-fernando-barangays.geojson"

_PASSWORD_HASHER = PasswordHasher()

BASELINE_INCIDENT_TYPES: tuple[tuple[str, str, str], ...] = (
    ("Fire", "Structural, residential, brush, or wildland fire.", "#DC2626"),
    ("Flood", "Flash flood, river overflow, or inundated roadway.", "#2563EB"),
    ("Vehicular Accident", "Road crash, collision, or trapped motorists.", "#EAB308"),
    ("Medical", "Trauma, cardiac, or urgent medical rescue.", "#16A34A"),
    ("Landslide", "Slope failure, mudslide, or rockfall blocking access.", "#7C3AED"),
)

SAMPLE_RESPONDERS: tuple[tuple[str, str, str, str], ...] = (
    ("FIRE-01", "Fire Team Alpha", "Fire", "Halapitan"),
    ("MED-01", "EMS Unit Bravo", "Medical", "Little Baguio"),
    ("RESCUE-01", "Swiftwater Charlie", "Rescue", "Namnam"),
    ("RESCUE-02", "SAR Delta", "Rescue", "Kalagangan"),
    ("SAR-01", "Field Recon Echo", "General", "San Jose"),
    ("PATROL-01", "Mobile Patrol Foxtrot", "Rescue", "Kibongcog"),
)

# Multi-barangay 5-minute beacon corridor (Kalagangan -> Bulalang -> Dao -> Palacpacan
# -> Iglugsad -> Kibongcog) so Live Map and Responder Detail clearly showcase an active
# responder breadcrumb trail.
PATROL_BEACON_ROUTE: tuple[tuple[float, float, int], ...] = (
    (125.3629, 7.7050, 47),
    (125.3615, 7.7240, 42),
    (125.3600, 7.7450, 37),
    (125.3540, 7.7640, 32),
    (125.3485, 7.7820, 27),
    (125.3575, 7.7960, 22),
    (125.3640, 7.8120, 17),
    (125.3610, 7.8275, 12),
    (125.3460, 7.8440, 7),
    (125.3290, 7.8590, 2),
)

SAMPLE_TEMPLATES: tuple[tuple[str, str, str], ...] = (
    (
        "Flood Evacuation Advisory",
        "Evacuation",
        "LDRRMO ADVISORY: Rising river levels reported. Residents in low-lying "
        "barangays prepare for immediate evacuation to designated centers.",
    ),
    (
        "Landslide Road Closure",
        "Hazard",
        "LDRRMO ADVISORY: Roadway blocked due to landslide debris. Use alternate "
        "routes and keep clear of steep slopes until cleared.",
    ),
    (
        "Typhoon Standby Notice",
        "Weather",
        "LDRRMO ADVISORY: Severe weather alert active for San Fernando. All field "
        "units report readiness and maintain 5-minute GPS beacons.",
    ),
    (
        "Medical Triage Assembly",
        "Medical",
        "LDRRMO ADVISORY: Mass casualty triage station established at Halapitan "
        "Covered Court. Route priority trauma cases there.",
    ),
)

# (code, barangay, type_name, status, source, reporter_cs, assigned_cs, hours_ago, details, note)
SAMPLE_INCIDENTS: tuple[
    tuple[str, str, str, str, str, str | None, str | None, int, str, str | None], ...
] = (
    (
        "RPT-SF0001",
        "Halapitan",
        "Fire",
        "dispatched",
        "rf_aprs",
        "FIRE-01",
        "FIRE-01",
        18,
        "Residential kitchen fire reported behind Halapitan public market.",
        "ACK RPT-SF0001 En route from Halapitan station.",
    ),
    (
        "RPT-SF0002",
        "Little Baguio",
        "Medical",
        "open",
        "rf_aprs",
        "MED-01",
        None,
        16,
        "Elderly resident experiencing chest pain near barangay hall.",
        "Verified via barangay health worker radio check.",
    ),
    (
        "RPT-SF0003",
        "Namnam",
        "Flood",
        "open",
        "rf_aprs",
        "RESCUE-01",
        None,
        2,
        "Knee-deep water crossing purok 3 approach road after heavy rain.",
        None,
    ),
    (
        "RPT-SF0004",
        "Kalagangan",
        "Landslide",
        "dispatched",
        "rf_aprs",
        "RESCUE-02",
        "RESCUE-02",
        12,
        "Soil and boulders partially blocking single lane near ridge bend.",
        "Dispatched SAR Delta with chainsaw and barrier cones.",
    ),
    (
        "RPT-SF0005",
        "San Jose",
        "Vehicular Accident",
        "resolved",
        "rf_aprs",
        "SAR-01",
        "MED-01",
        30,
        "Two motorcycles collided on wet curve; minor abrasions only.",
        "Patients treated on scene; roadway cleared.",
    ),
    (
        "RPT-SF0006",
        "Bonacao",
        "Flood",
        "open",
        "rf_aprs",
        "RESCUE-01",
        None,
        10,
        "Creek overflowing near footbridge; 4 households monitoring levels.",
        "Confirmed with Bonacao BDRRMC captain.",
    ),
    (
        "RPT-SF0007",
        "Cabuling",
        "Fire",
        "resolved",
        "rf_aprs",
        "FIRE-01",
        "FIRE-01",
        40,
        "Grass fire near vacant lot contained before reaching homes.",
        "Fire fully extinguished and mopping up completed.",
    ),
    (
        "RPT-SF0008",
        "Kawayan",
        "Medical",
        "open",
        "rf_aprs",
        "MED-01",
        None,
        1,
        "Farm worker laceration injury requesting transport assistance.",
        None,
    ),
    (
        "RPT-SF0009",
        "Cayaga",
        "Landslide",
        "open",
        "rf_aprs",
        "RESCUE-02",
        None,
        8,
        "Minor embankment slip near culvert; passable to light vehicles.",
        "Engineering office notified for clearing schedule.",
    ),
    (
        "RPT-SF0010",
        "Dao",
        "Vehicular Accident",
        "dispatched",
        "rf_aprs",
        "SAR-01",
        "SAR-01",
        5,
        "Delivery truck stalled sideways blocking southbound shoulder.",
        "Traffic marshals and SAR Echo en route.",
    ),
    (
        "RPT-SF0011",
        "Durian",
        "Flood",
        "resolved",
        "rf_aprs",
        "RESCUE-01",
        "RESCUE-01",
        48,
        "Culvert clogged with debris causing localized street flooding.",
        "Debris cleared and water receded.",
    ),
    (
        "RPT-SF0012",
        "Iglugsad",
        "Medical",
        "dismissed",
        "rf_aprs",
        "SAR-01",
        None,
        24,
        "Accidental test distress trigger during morning radio check.",
        "Dismissed after unit confirmed drill/test packet.",
    ),
    (
        "RPT-SF0013",
        "Kibongcog",
        "Fire",
        "open",
        "manual",
        None,
        None,
        3,
        "Hotline call reporting smoke sighted east of school perimeter.",
        None,
    ),
    (
        "RPT-SF0014",
        "Malayanan",
        "Landslide",
        "open",
        "manual",
        None,
        None,
        14,
        "Barangay secretary phoned in crack observed along hillside trail.",
        "Logged for field inspection by rescue team.",
    ),
    (
        "RPT-SF0015",
        "Tugop",
        "Vehicular Accident",
        "resolved",
        "manual",
        None,
        "MED-01",
        36,
        "Single-vehicle skid into drainage canal; driver unhurt.",
        "Tow assistance completed; closed.",
    ),
)


def _point_wkt(lon: float, lat: float) -> str:
    return f"SRID=4326;POINT({lon:.6f} {lat:.6f})"


def _resolve_barangay_id(session: Session, lon: float, lat: float) -> int | None:
    row = session.execute(
        text(
            """
            SELECT id
            FROM barangays
            WHERE ST_Contains(boundary, ST_SetSRID(ST_MakePoint(:lon, :lat), 4326))
            LIMIT 1
            """
        ),
        {"lon": lon, "lat": lat},
    ).first()
    return int(row[0]) if row is not None else None


def _barangay_surface_point(session: Session, barangay_id: int) -> tuple[float, float]:
    row = session.execute(
        text(
            """
            SELECT
                ST_X(ST_PointOnSurface(boundary)) AS lon,
                ST_Y(ST_PointOnSurface(boundary)) AS lat
            FROM barangays
            WHERE id = :barangay_id
            """
        ),
        {"barangay_id": barangay_id},
    ).one()
    return float(row[0]), float(row[1])


def _seed_barangays(session: Session) -> dict[str, Barangay]:
    data = json.loads(GEOJSON_PATH.read_text(encoding="utf-8"))
    existing = {b.name: b for b in session.scalars(select(Barangay)).all()}

    for feature in data["features"]:
        props = feature["properties"]
        name = str(props["adm4_en"]).strip()
        if name in existing:
            continue
        psgc_code = str(props["adm4_psgc"]).strip() if props.get("adm4_psgc") else None
        geojson_str = json.dumps(feature["geometry"])
        session.execute(
            text(
                """
                INSERT INTO barangays (psgc_code, name, area_km2, boundary, centroid)
                VALUES (
                    :psgc_code,
                    :name,
                    round(
                        (
                            ST_Area(
                                ST_SetSRID(ST_Multi(ST_GeomFromGeoJSON(:geojson)), 4326)::geography
                            ) / 1000000.0
                        )::numeric,
                        2
                    )::double precision,
                    ST_SetSRID(ST_Multi(ST_GeomFromGeoJSON(:geojson)), 4326),
                    ST_Centroid(
                        ST_SetSRID(ST_Multi(ST_GeomFromGeoJSON(:geojson)), 4326)
                    )::geography
                )
                """
            ),
            {"psgc_code": psgc_code, "name": name, "geojson": geojson_str},
        )
    session.flush()
    return {b.name: b for b in session.scalars(select(Barangay)).all()}


def _seed_incident_types(session: Session) -> dict[str, IncidentType]:
    existing = {it.name: it for it in session.scalars(select(IncidentType)).all()}
    for name, description, color_hex in BASELINE_INCIDENT_TYPES:
        if name in existing:
            continue
        it = IncidentType(
            name=name,
            description=description,
            color_hex=color_hex,
            is_system=True,
            is_active=True,
        )
        session.add(it)
    session.flush()
    return {it.name: it for it in session.scalars(select(IncidentType)).all()}


def _seed_system_settings(session: Session, settings: Settings) -> None:
    existing_keys = set(session.scalars(select(SystemSetting.key)).all())
    defaults: dict[str, Any] = {
        "hq_latitude": settings.hq_latitude,
        "hq_longitude": settings.hq_longitude,
        "tx_delay_ms": settings.rf_default_txdelay_ms,
    }
    for key, value in defaults.items():
        if key not in existing_keys:
            session.add(SystemSetting(key=key, value=value))
    session.flush()


def _seed_users(session: Session, settings: Settings) -> dict[str, User]:
    existing = {u.username: u for u in session.scalars(select(User)).all()}
    desired = (
        (
            settings.seed_admin_username,
            "LDRRMO Operations Admin",
            settings.seed_admin_password,
            "admin",
        ),
        (
            settings.seed_dispatcher_username,
            "LDRRMO Radio Dispatcher",
            settings.seed_dispatcher_password,
            "dispatcher",
        ),
    )

    for username, full_name, raw_password, role in desired:
        if username in existing:
            continue
        if not raw_password.strip():
            raise RuntimeError(
                "SEED_ADMIN_PASSWORD and SEED_DISPATCHER_PASSWORD must be configured "
                "before seeding demo users."
            )
        user = User(
            username=username,
            full_name=full_name,
            password_hash=_PASSWORD_HASHER.hash(raw_password),
            role=role,
            is_active=True,
        )
        session.add(user)
    session.flush()
    return {u.username: u for u in session.scalars(select(User)).all()}


def _seed_responders_and_beacons(
    session: Session,
    barangays_by_name: dict[str, Barangay],
    admin_user: User,
    now: datetime,
) -> dict[str, Responder]:
    existing = {r.call_sign: r for r in session.scalars(select(Responder)).all()}
    for call_sign, display_name, team_type, barangay_name in SAMPLE_RESPONDERS:
        if call_sign in existing:
            continue
        barangay = barangays_by_name[barangay_name]
        responder = Responder(
            call_sign=call_sign,
            display_name=display_name,
            team_type=team_type,
            assigned_barangay_id=barangay.id,
            is_registered=True,
            is_active=True,
            onboarded_by_user_id=admin_user.id,
        )
        session.add(responder)
    session.flush()

    responders_by_cs = {r.call_sign: r for r in session.scalars(select(Responder)).all()}
    offsets = ((-0.0012, -0.0008, 30), (-0.0005, -0.0003, 15), (0.0, 0.0, 2))

    for call_sign, _, _, barangay_name in SAMPLE_RESPONDERS:
        responder = responders_by_cs[call_sign]
        existing_count = session.scalar(
            select(func.count())
            .select_from(ResponderLocation)
            .where(ResponderLocation.responder_id == responder.id)
        )
        if existing_count and existing_count > 0:
            continue

        base_lon, base_lat = _barangay_surface_point(session, barangays_by_name[barangay_name].id)
        waypoints = (
            PATROL_BEACON_ROUTE
            if call_sign == "PATROL-01"
            else tuple(
                (base_lon + d_lon, base_lat + d_lat, mins_ago)
                for d_lon, d_lat, mins_ago in offsets
            )
        )
        latest_ts: datetime | None = None
        for lon, lat, mins_ago in waypoints:
            ts = now - timedelta(minutes=mins_ago)
            latest_ts = ts
            resolved_bg = _resolve_barangay_id(session, lon, lat)
            bcn_msg = Message(
                direction="incoming",
                sender_responder_id=responder.id,
                body=f"Beacon from {call_sign}",
                raw_tnc2=f"S247>APRS:/{ts:%H%M%S}h0755.12N/12519.72E>[BCN|{call_sign}]",
                decoded_payload={"kind": "beacon", "sender": call_sign},
                location=_point_wkt(lon, lat),
                transmission_status="received",
                received_at=ts,
            )
            session.add(bcn_msg)
            session.flush()
            session.add(
                ResponderLocation(
                    responder_id=responder.id,
                    barangay_id=resolved_bg,
                    received_message_id=bcn_msg.id,
                    location=_point_wkt(lon, lat),
                    recorded_at=ts,
                    received_at=ts,
                )
            )
        if latest_ts is not None:
            responder.last_seen_at = latest_ts

    session.flush()
    return responders_by_cs


def _seed_advisory_templates(session: Session, admin_user: User) -> None:
    existing_titles = set(session.scalars(select(AdvisoryTemplate.title)).all())
    for title, category, body in SAMPLE_TEMPLATES:
        if title in existing_titles:
            continue
        session.add(
            AdvisoryTemplate(
                title=title,
                category=category,
                body=body,
                created_by_user_id=admin_user.id,
            )
        )
    session.flush()


def _seed_incidents_and_messages(
    session: Session,
    barangays_by_name: dict[str, Barangay],
    types_by_name: dict[str, IncidentType],
    responders_by_cs: dict[str, Responder],
    dispatcher_user: User,
    settings: Settings,
    now: datetime,
) -> None:
    existing_codes = set(session.scalars(select(IncidentReport.report_code)).all())

    for (
        code,
        barangay_name,
        type_name,
        status,
        source,
        reporter_cs,
        assigned_cs,
        hours_ago,
        details,
        note_text,
    ) in SAMPLE_INCIDENTS:
        if code in existing_codes:
            continue

        bg = barangays_by_name[barangay_name]
        lon, lat = _barangay_surface_point(session, bg.id)
        resolved_bg_id = _resolve_barangay_id(session, lon, lat) or bg.id
        reported_at = now - timedelta(hours=hours_ago)
        reporter = responders_by_cs[reporter_cs] if reporter_cs else None
        assigned = responders_by_cs[assigned_cs] if assigned_cs else None

        source_msg: Message | None = None
        if source == "rf_aprs" and reporter is not None:
            source_msg = Message(
                direction="incoming",
                sender_responder_id=reporter.id,
                body=details,
                raw_tnc2=(
                    f"S247>APRS:/{reported_at:%H%M%S}h0755.12N/12519.72E>"
                    f"[IR|{reporter.call_sign}|{type_name}|{code}]{details}"
                ),
                decoded_payload={
                    "kind": "incident_report",
                    "sender": reporter.call_sign,
                    "incident_type": type_name,
                    "report_id": code,
                },
                location=_point_wkt(lon, lat),
                transmission_status="received",
                received_at=reported_at,
            )
            session.add(source_msg)
            session.flush()

        dispatched_at = (
            reported_at + timedelta(minutes=20)
            if status in ("dispatched", "resolved")
            else None
        )
        resolved_at = reported_at + timedelta(hours=2) if status == "resolved" else None
        dismissed_at = reported_at + timedelta(minutes=15) if status == "dismissed" else None

        report = IncidentReport(
            report_code=code,
            source_message_id=source_msg.id if source_msg else None,
            incident_type_id=types_by_name[type_name].id,
            raw_incident_type_name=type_name if source == "rf_aprs" else None,
            responder_id=reporter.id if reporter else None,
            assigned_responder_id=assigned.id if assigned else None,
            created_by_user_id=dispatcher_user.id if source == "manual" else None,
            barangay_id=resolved_bg_id,
            location=_point_wkt(lon, lat),
            location_description=f"Barangay {barangay_name}, San Fernando, Bukidnon",
            details=details,
            status=status,
            source=source,
            reported_at=reported_at,
            dispatched_at=dispatched_at,
            resolved_at=resolved_at,
            dismissed_at=dismissed_at,
        )
        session.add(report)
        session.flush()

        if note_text:
            is_rf_ack = note_text.startswith("ACK ")
            session.add(
                IncidentNote(
                    incident_report_id=report.id,
                    user_id=None if is_rf_ack else dispatcher_user.id,
                    note=note_text,
                )
            )

    outgoing_count = session.scalar(
        select(func.count()).select_from(Message).where(Message.direction == "outgoing")
    )
    if not outgoing_count:
        hq_wkt = _point_wkt(settings.hq_longitude, settings.hq_latitude)
        outgoing_samples = (
            (
                "DISPATCH FIRE-01: Fire at Halapitan (RPT-SF0001)",
                now - timedelta(hours=17, minutes=40),
            ),
            (
                "All units maintain 5-minute GPS beacons during heavy rain.",
                now - timedelta(hours=4),
            ),
        )
        for text_body, sent_ts in outgoing_samples:
            msg = Message(
                direction="outgoing",
                sender_user_id=dispatcher_user.id,
                body=text_body,
                raw_tnc2=f"S247>APRS:/{sent_ts:%H%M%S}h0755.12N/12519.72E-[QM|S247]{text_body}",
                decoded_payload={"kind": "quick_message", "sender": "S247", "message": text_body},
                location=hq_wkt,
                transmission_status="audio_complete",
                sent_at=sent_ts,
            )
            session.add(msg)
            session.flush()
            session.add(
                MessageTransmissionAttempt(
                    message_id=msg.id,
                    attempt_number=1,
                    status="audio_complete",
                    result_details="Seeded initial broadcast attempt.",
                    attempted_at=sent_ts,
                )
            )
    session.flush()


def collect_table_counts(session: Session) -> dict[str, int]:
    """Return current row counts across all 11 normalized tables."""
    models = (
        ("users", User),
        ("barangays", Barangay),
        ("incident_types", IncidentType),
        ("responders", Responder),
        ("responder_locations", ResponderLocation),
        ("messages", Message),
        ("message_transmission_attempts", MessageTransmissionAttempt),
        ("advisory_templates", AdvisoryTemplate),
        ("incident_reports", IncidentReport),
        ("incident_notes", IncidentNote),
        ("system_settings", SystemSetting),
    )
    return {
        name: int(session.scalar(select(func.count()).select_from(model)) or 0)
        for name, model in models
    }


def seed_database(session: Session, settings: Settings | None = None) -> dict[str, int]:
    """Idempotently populate all reference and sample operational data."""
    cfg = settings or get_settings()
    now = datetime.now(UTC)

    barangays_by_name = _seed_barangays(session)
    types_by_name = _seed_incident_types(session)
    _seed_system_settings(session, cfg)
    users_by_name = _seed_users(session, cfg)

    admin_user = users_by_name[cfg.seed_admin_username]
    dispatcher_user = users_by_name[cfg.seed_dispatcher_username]

    responders_by_cs = _seed_responders_and_beacons(session, barangays_by_name, admin_user, now)
    _seed_advisory_templates(session, admin_user)
    _seed_incidents_and_messages(
        session,
        barangays_by_name,
        types_by_name,
        responders_by_cs,
        dispatcher_user,
        cfg,
        now,
    )
    session.commit()
    return collect_table_counts(session)


def main() -> None:
    """CLI entrypoint for `python -m app.db.seed`."""
    session = get_session_factory()()
    try:
        counts = seed_database(session)
    finally:
        session.close()

    print("SAFER 247 database seed complete (idempotent):")
    for table_name, count in counts.items():
        print(f"  {table_name:32s} {count}")


if __name__ == "__main__":
    main()
