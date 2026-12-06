"""Incident Reports CRUD, PostGIS Nearest Responders, Dispatch & Notes."""

from __future__ import annotations

import uuid
from datetime import UTC, datetime
from typing import Annotated, Any, Literal

from fastapi import APIRouter, Depends, Query, Response
from fastapi.responses import JSONResponse
from geoalchemy2 import Geometry
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import cast, func, or_, select
from sqlalchemy.orm import Session, aliased

from app.core.errors import ApiError
from app.core.pagination import (
    ListParams,
    build_list_response,
    get_list_params,
    resolve_sort_column,
)
from app.core.security import require_admin, require_auth
from app.db.models import (
    Barangay,
    IncidentNote,
    IncidentReport,
    IncidentType,
    Responder,
    ResponderLocation,
    User,
)
from app.db.session import get_db
from app.radio import generate_report_id
from app.radio.codecs.safer_tag import MAX_BODY_LENGTH, MAX_REPORT_ID_LENGTH
from app.services.gis import resolve_barangay_by_point
from app.services.rf_tx import transmit_quick_message

router = APIRouter(prefix="/api/v1/incident-reports", tags=["Incident Reports"])

IncidentStatusLiteral = Literal["open", "dispatched", "resolved", "dismissed"]
IncidentSourceLiteral = Literal["rf_aprs", "manual"]


class IncidentNoteOut(BaseModel):
    """Operational timeline note (including automated RF ACK entries)."""

    id: uuid.UUID
    incident_report_id: uuid.UUID
    user_id: uuid.UUID | None
    author_username: str | None
    author_full_name: str | None
    note: str
    created_at: datetime


class IncidentReportOut(BaseModel):
    """Enriched incident report record returned by list and detail endpoints."""

    id: uuid.UUID
    report_code: str
    source_message_id: uuid.UUID | None
    incident_type_id: int | None
    incident_type_name: str | None
    incident_type_color: str | None
    raw_incident_type_name: str | None
    is_unlisted_type: bool
    responder_id: uuid.UUID | None
    reporter_call_sign: str | None
    reporter_is_registered: bool | None
    assigned_responder_id: uuid.UUID | None
    assigned_responder_call_sign: str | None
    created_by_user_id: uuid.UUID | None
    barangay_id: int | None
    barangay_name: str | None
    lat: float | None
    lng: float | None
    location_description: str | None
    details: str
    status: str
    source: str
    reported_at: datetime
    dispatched_at: datetime | None
    resolved_at: datetime | None
    dismissed_at: datetime | None
    created_at: datetime
    updated_at: datetime


class IncidentReportDetailOut(IncidentReportOut):
    """Incident detail including chronological operational notes."""

    notes: list[IncidentNoteOut]


class IncidentReportListResponse(BaseModel):
    """Paginated incident report list envelope."""

    data: list[IncidentReportOut]
    meta: dict[str, int]


class IncidentReportCreateRequest(BaseModel):
    """Payload to manually log an incident report."""

    report_code: str | None = Field(default=None, min_length=1, max_length=MAX_REPORT_ID_LENGTH)
    incident_type_id: int | None = None
    barangay_id: int | None = None
    lat: float | None = Field(default=None, ge=-90.0, le=90.0)
    lng: float | None = Field(default=None, ge=-180.0, le=180.0)
    location_description: str | None = Field(default=None, max_length=240)
    details: str = Field(min_length=1, max_length=2000)
    reported_at: datetime | None = None


class IncidentReportUpdateRequest(BaseModel):
    """Partial update payload for incident details, reclassification, or status."""

    model_config = ConfigDict(extra="forbid")

    incident_type_id: int | None = None
    barangay_id: int | None = None
    assigned_responder_id: uuid.UUID | None = None
    lat: float | None = Field(default=None, ge=-90.0, le=90.0)
    lng: float | None = Field(default=None, ge=-180.0, le=180.0)
    location_description: str | None = Field(default=None, max_length=240)
    details: str | None = Field(default=None, min_length=1, max_length=2000)
    status: IncidentStatusLiteral | None = None


class DispatchRequest(BaseModel):
    """Simple Dispatch payload assigning an active responder + optional APRS TX."""

    assigned_responder_id: uuid.UUID
    send_aprs_dispatch: bool = True
    custom_message: str | None = Field(default=None, min_length=1, max_length=MAX_BODY_LENGTH)


class DispatchMessageSummaryOut(BaseModel):
    """Outgoing dispatch message summary."""

    id: uuid.UUID
    body: str
    raw_tnc2: str | None
    transmission_status: str
    sent_at: datetime | None


class DispatchResponse(BaseModel):
    """Response returned by `POST /api/v1/incident-reports/{id}/dispatch`."""

    incident: IncidentReportDetailOut
    dispatch_message: DispatchMessageSummaryOut | None
    audio_wav_base64: str | None
    rf_gateway_offline: bool


class NearestResponderOut(BaseModel):
    """Active responder ranked by PostGIS `ST_Distance` from incident coordinates."""

    responder_id: uuid.UUID
    call_sign: str
    display_name: str | None
    team_type: str
    is_registered: bool
    # Report code of another unresolved incident this unit is already dispatched to (UI shows
    # a grey "On RPT-x" label); busy units stay selectable so the dispatcher decides.
    busy_report_code: str | None
    distance_meters: float
    distance_km: float
    lat: float
    lng: float
    barangay_name: str | None
    recorded_at: datetime


class NearestRespondersResponse(BaseModel):
    """Nearest responders response envelope."""

    data: list[NearestResponderOut]
    incident_has_location: bool


class IncidentNoteCreateRequest(BaseModel):
    """Payload to append an operational note."""

    note: str = Field(min_length=1, max_length=2000)


class IncidentNotesListResponse(BaseModel):
    """Chronological operational notes list."""

    data: list[IncidentNoteOut]


def _incident_select_statement():
    # Alias `responders` twice because an incident links both a reporter and a dispatched unit.
    reporter = aliased(Responder, name="reporter")
    assigned = aliased(Responder, name="assigned_responder")
    stmt = (
        select(
            IncidentReport,
            IncidentType.name.label("incident_type_name"),
            IncidentType.color_hex.label("incident_type_color"),
            reporter.call_sign.label("reporter_call_sign"),
            reporter.is_registered.label("reporter_is_registered"),
            assigned.call_sign.label("assigned_responder_call_sign"),
            Barangay.name.label("barangay_name"),
            func.ST_Y(cast(IncidentReport.location, Geometry)).label("lat"),
            func.ST_X(cast(IncidentReport.location, Geometry)).label("lng"),
        )
        .outerjoin(IncidentType, IncidentReport.incident_type_id == IncidentType.id)
        .outerjoin(reporter, IncidentReport.responder_id == reporter.id)
        .outerjoin(assigned, IncidentReport.assigned_responder_id == assigned.id)
        .outerjoin(Barangay, IncidentReport.barangay_id == Barangay.id)
    )
    return stmt


def _row_to_incident_out(row: Any) -> IncidentReportOut:
    inc: IncidentReport = row["IncidentReport"]
    return IncidentReportOut(
        id=inc.id,
        report_code=inc.report_code,
        source_message_id=inc.source_message_id,
        incident_type_id=inc.incident_type_id,
        incident_type_name=row["incident_type_name"],
        incident_type_color=row["incident_type_color"],
        raw_incident_type_name=inc.raw_incident_type_name,
        is_unlisted_type=inc.incident_type_id is None and bool(inc.raw_incident_type_name),
        responder_id=inc.responder_id,
        reporter_call_sign=row["reporter_call_sign"],
        reporter_is_registered=row["reporter_is_registered"],
        assigned_responder_id=inc.assigned_responder_id,
        assigned_responder_call_sign=row["assigned_responder_call_sign"],
        created_by_user_id=inc.created_by_user_id,
        barangay_id=inc.barangay_id,
        barangay_name=row["barangay_name"],
        lat=float(row["lat"]) if row["lat"] is not None else None,
        lng=float(row["lng"]) if row["lng"] is not None else None,
        location_description=inc.location_description,
        details=inc.details,
        status=inc.status,
        source=inc.source,
        reported_at=inc.reported_at,
        dispatched_at=inc.dispatched_at,
        resolved_at=inc.resolved_at,
        dismissed_at=inc.dismissed_at,
        created_at=inc.created_at,
        updated_at=inc.updated_at,
    )


def _fetch_notes(db: Session, incident_id: uuid.UUID) -> list[IncidentNoteOut]:
    rows = (
        db.execute(
            select(
                IncidentNote,
                User.username.label("author_username"),
                User.full_name.label("author_full_name"),
            )
            .outerjoin(User, IncidentNote.user_id == User.id)
            .where(IncidentNote.incident_report_id == incident_id)
            .order_by(IncidentNote.created_at.asc())
        )
        .mappings()
        .all()
    )
    return [
        IncidentNoteOut(
            id=row["IncidentNote"].id,
            incident_report_id=row["IncidentNote"].incident_report_id,
            user_id=row["IncidentNote"].user_id,
            author_username=row["author_username"],
            author_full_name=row["author_full_name"],
            note=row["IncidentNote"].note,
            created_at=row["IncidentNote"].created_at,
        )
        for row in rows
    ]


def _fetch_incident_detail(db: Session, incident_id: uuid.UUID) -> IncidentReportDetailOut:
    row = (
        db.execute(_incident_select_statement().where(IncidentReport.id == incident_id))
        .mappings()
        .first()
    )
    if row is None:
        raise ApiError(404, "NOT_FOUND", "Incident report not found.")
    base = _row_to_incident_out(row)
    return IncidentReportDetailOut(**base.model_dump(), notes=_fetch_notes(db, incident_id))


def _apply_status_timestamp(incident: IncidentReport, new_status: str, now: datetime) -> None:
    # Auto-stamp milestone timestamps the first time an incident enters each lifecycle state
    # (`open -> dispatched -> resolved` | `dismissed`).
    incident.status = new_status
    if new_status == "dispatched" and incident.dispatched_at is None:
        incident.dispatched_at = now
    elif new_status == "resolved" and incident.resolved_at is None:
        incident.resolved_at = now
    elif new_status == "dismissed" and incident.dismissed_at is None:
        incident.dismissed_at = now


@router.get("", response_model=IncidentReportListResponse)
def list_incident_reports(
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
    params: Annotated[ListParams, Depends(get_list_params)],
    status: Annotated[IncidentStatusLiteral | None, Query()] = None,
    incident_type_id: Annotated[int | None, Query()] = None,
    barangay_id: Annotated[int | None, Query()] = None,
    source: Annotated[IncidentSourceLiteral | None, Query()] = None,
    unlisted_only: Annotated[bool | None, Query()] = None,
    date_from: Annotated[datetime | None, Query()] = None,
    date_to: Annotated[datetime | None, Query()] = None,
) -> dict[str, Any]:
    """List incident reports with pagination, multi-criteria filtering, search, and sorting."""
    filters = []
    if status is not None:
        filters.append(IncidentReport.status == status)
    if incident_type_id is not None:
        filters.append(IncidentReport.incident_type_id == incident_type_id)
    if barangay_id is not None:
        filters.append(IncidentReport.barangay_id == barangay_id)
    if source is not None:
        filters.append(IncidentReport.source == source)
    if unlisted_only is True:
        filters.append(IncidentReport.incident_type_id.is_(None))
        filters.append(IncidentReport.raw_incident_type_name.is_not(None))
    if date_from is not None:
        filters.append(IncidentReport.reported_at >= date_from)
    if date_to is not None:
        filters.append(IncidentReport.reported_at <= date_to)
    if params.q:
        pattern = f"%{params.q}%"
        filters.append(
            or_(
                IncidentReport.report_code.ilike(pattern),
                IncidentReport.details.ilike(pattern),
                IncidentReport.location_description.ilike(pattern),
                IncidentReport.raw_incident_type_name.ilike(pattern),
            )
        )

    total = int(
        db.scalar(select(func.count()).select_from(IncidentReport).where(*filters)) or 0
    )
    order_expr = resolve_sort_column(
        params.sort,
        {
            "reported_at": IncidentReport.reported_at,
            "created_at": IncidentReport.created_at,
            "updated_at": IncidentReport.updated_at,
            "status": IncidentReport.status,
            "report_code": IncidentReport.report_code,
        },
        IncidentReport.reported_at.desc(),
    )

    rows = (
        db.execute(
            _incident_select_statement()
            .where(*filters)
            .order_by(order_expr)
            .offset(params.offset)
            .limit(params.limit)
        )
        .mappings()
        .all()
    )
    data = [_row_to_incident_out(row).model_dump(mode="json") for row in rows]
    return build_list_response(data, total=total, page=params.page, limit=params.limit)


@router.get("/{incident_id}", response_model=IncidentReportDetailOut)
def get_incident_report(
    incident_id: uuid.UUID,
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> IncidentReportDetailOut:
    """Fetch a single incident report with full operational notes."""
    return _fetch_incident_detail(db, incident_id)


@router.post("", response_model=IncidentReportDetailOut, status_code=201)
def create_incident_report(
    payload: IncidentReportCreateRequest,
    user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> JSONResponse:
    """Create a manual incident report (`201 + Location`, auto-resolves Barangay via PostGIS)."""
    if (payload.lat is None) != (payload.lng is None):
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "Both lat and lng must be provided together.",
            details=[{"field": "lat", "message": "Provide both lat and lng or neither."}],
        )

    details = payload.details.strip()
    if not details:
        raise ApiError(422, "VALIDATION_ERROR", "Incident details cannot be blank.")

    report_code = (
        payload.report_code.strip().upper() if payload.report_code else generate_report_id()
    )
    if not report_code:
        raise ApiError(422, "VALIDATION_ERROR", "Report code cannot be blank.")

    # Enforce the partial unique index rule (`responder_id IS NULL`) for manual reports.
    dup = db.scalar(
        select(IncidentReport).where(
            IncidentReport.responder_id.is_(None),
            func.upper(IncidentReport.report_code) == report_code,
        )
    )
    if dup is not None:
        raise ApiError(409, "CONFLICT", f"Manual report code '{report_code}' already exists.")

    if (
        payload.incident_type_id is not None
        and db.get(IncidentType, payload.incident_type_id) is None
    ):
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            f"Incident type ID {payload.incident_type_id} does not exist.",
            details=[{"field": "incident_type_id", "message": "Incident type not found."}],
        )

    resolved_barangay_id = payload.barangay_id
    if resolved_barangay_id is not None and db.get(Barangay, resolved_barangay_id) is None:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            f"Barangay ID {resolved_barangay_id} does not exist.",
            details=[{"field": "barangay_id", "message": "Barangay not found."}],
        )

    # Auto-resolve San Fernando barangay from pin coords unless the caller explicitly picked one.
    location_wkt: str | None = None
    if payload.lat is not None and payload.lng is not None:
        location_wkt = f"SRID=4326;POINT({payload.lng:.6f} {payload.lat:.6f})"
        if resolved_barangay_id is None:
            matched_bg = resolve_barangay_by_point(db, payload.lat, payload.lng)
            if matched_bg is not None:
                resolved_barangay_id = matched_bg.id

    report = IncidentReport(
        report_code=report_code,
        incident_type_id=payload.incident_type_id,
        created_by_user_id=user.id,
        barangay_id=resolved_barangay_id,
        location=location_wkt,
        location_description=(
            payload.location_description.strip() if payload.location_description else None
        ),
        details=details,
        status="open",
        source="manual",
        reported_at=payload.reported_at or datetime.now(UTC),
    )
    db.add(report)
    db.commit()

    out = _fetch_incident_detail(db, report.id)
    return JSONResponse(
        status_code=201,
        content=out.model_dump(mode="json"),
        headers={"Location": f"/api/v1/incident-reports/{report.id}"},
    )


@router.patch("/{incident_id}", response_model=IncidentReportDetailOut)
def update_incident_report(
    incident_id: uuid.UUID,
    payload: IncidentReportUpdateRequest,
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> IncidentReportDetailOut:
    """Update incident details, reclassify type, reassign responder, or transition status."""
    incident = db.get(IncidentReport, incident_id)
    if incident is None:
        raise ApiError(404, "NOT_FOUND", "Incident report not found.")

    if (payload.lat is None) != (payload.lng is None):
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "Both lat and lng must be provided together.",
        )

    if "incident_type_id" in payload.model_fields_set:
        if payload.incident_type_id is not None and (
            db.get(IncidentType, payload.incident_type_id) is None
        ):
            raise ApiError(422, "VALIDATION_ERROR", "Incident type not found.")
        incident.incident_type_id = payload.incident_type_id

    if "assigned_responder_id" in payload.model_fields_set:
        if payload.assigned_responder_id is not None and (
            db.get(Responder, payload.assigned_responder_id) is None
        ):
            raise ApiError(422, "VALIDATION_ERROR", "Assigned responder not found.")
        incident.assigned_responder_id = payload.assigned_responder_id

    if "barangay_id" in payload.model_fields_set:
        if payload.barangay_id is not None and db.get(Barangay, payload.barangay_id) is None:
            raise ApiError(422, "VALIDATION_ERROR", "Barangay not found.")
        incident.barangay_id = payload.barangay_id

    if payload.lat is not None and payload.lng is not None:
        incident.location = f"SRID=4326;POINT({payload.lng:.6f} {payload.lat:.6f})"
        if "barangay_id" not in payload.model_fields_set:
            matched_bg = resolve_barangay_by_point(db, payload.lat, payload.lng)
            if matched_bg is not None:
                incident.barangay_id = matched_bg.id

    if "location_description" in payload.model_fields_set:
        incident.location_description = (
            payload.location_description.strip() if payload.location_description else None
        )
    if payload.details is not None:
        cleaned = payload.details.strip()
        if not cleaned:
            raise ApiError(422, "VALIDATION_ERROR", "Incident details cannot be blank.")
        incident.details = cleaned
    if payload.status is not None:
        _apply_status_timestamp(incident, payload.status, datetime.now(UTC))

    db.commit()
    return _fetch_incident_detail(db, incident_id)


@router.delete("/{incident_id}", status_code=204)
def delete_incident_report(
    incident_id: uuid.UUID,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> Response:
    """Hard-delete an incident report (`204 No Content`, Admin-only)."""
    incident = db.get(IncidentReport, incident_id)
    if incident is None:
        raise ApiError(404, "NOT_FOUND", "Incident report not found.")
    db.delete(incident)
    db.commit()
    return Response(status_code=204)


def _format_dispatch_text(
    call_sign: str,
    type_label: str,
    barangay_label: str,
    report_code: str,
) -> str:
    prefix = f"DISPATCH {call_sign}: "
    suffix = f" ({report_code})"
    middle = f"{type_label} at {barangay_label}"
    max_middle = MAX_BODY_LENGTH - len(prefix) - len(suffix)
    if max_middle <= 0:
        return f"{prefix}{report_code}"[:MAX_BODY_LENGTH]
    if len(middle) > max_middle:
        middle = middle[: max(0, max_middle - 3)].rstrip() + "..."
    return f"{prefix}{middle}{suffix}"


@router.post("/{incident_id}/dispatch", response_model=DispatchResponse)
def dispatch_incident_report(
    incident_id: uuid.UUID,
    payload: DispatchRequest,
    user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> DispatchResponse:
    """Assign (or reassign) one active responder, mark dispatched, optionally transmit APRS TX."""
    incident = db.get(IncidentReport, incident_id)
    if incident is None:
        raise ApiError(404, "NOT_FOUND", "Incident report not found.")
    # Lifecycle is `open -> dispatched -> resolved | dismissed`: dispatch (and reassign while
    # already dispatched) is only valid before the incident is closed.
    if incident.status not in ("open", "dispatched"):
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            f"Cannot dispatch an incident that is already {incident.status}.",
        )

    responder = db.get(Responder, payload.assigned_responder_id)
    if responder is None:
        raise ApiError(404, "NOT_FOUND", "Responder not found.")
    # Reject dispatching deactivated responders so retired/lost units cannot be assigned.
    if not responder.is_active:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            f"Responder '{responder.call_sign}' is inactive and cannot be dispatched.",
        )

    now = datetime.now(UTC)
    # Reassign: remember who held the incident so the timeline records the hand-over.
    previous = (
        db.get(Responder, incident.assigned_responder_id)
        if incident.assigned_responder_id is not None
        else None
    )
    is_reassign = previous is not None and previous.id != responder.id
    incident.assigned_responder_id = responder.id
    _apply_status_timestamp(incident, "dispatched", now)

    dispatch_summary: DispatchMessageSummaryOut | None = None
    audio_wav_base64: str | None = None
    rf_gateway_offline = False

    if payload.send_aprs_dispatch:
        if payload.custom_message is not None:
            msg_text = payload.custom_message
        else:
            inc_type = (
                db.get(IncidentType, incident.incident_type_id)
                if incident.incident_type_id is not None
                else None
            )
            bg = db.get(Barangay, incident.barangay_id) if incident.barangay_id else None
            type_label = (
                inc_type.name
                if inc_type is not None
                else (incident.raw_incident_type_name or "Incident")
            )
            bg_label = bg.name if bg is not None else "San Fernando"
            msg_text = _format_dispatch_text(
                responder.call_sign, type_label, bg_label, incident.report_code
            )

        # `transmit_quick_message` flushes without committing so the dispatch status change,
        # outgoing message, TX attempt, and operational note all commit atomically below.
        tx_result = transmit_quick_message(db, sender_user=user, body=msg_text, use_gps=True)
        audio_wav_base64 = tx_result.audio_wav_base64
        rf_gateway_offline = tx_result.rf_gateway_offline
        dispatch_summary = DispatchMessageSummaryOut(
            id=tx_result.message.id,
            body=tx_result.message.body,
            raw_tnc2=tx_result.message.raw_tnc2,
            transmission_status=tx_result.message.transmission_status,
            sent_at=tx_result.message.sent_at,
        )
        tx_detail = f"APRS TX: {tx_result.message.transmission_status}"
    else:
        tx_detail = "without APRS broadcast"

    if is_reassign and previous is not None:
        note_body = f"Reassigned {previous.call_sign} → {responder.call_sign} ({tx_detail})."
    else:
        note_body = f"Dispatched {responder.call_sign} ({tx_detail})."

    db.add(IncidentNote(incident_report_id=incident.id, user_id=user.id, note=note_body))
    db.commit()

    return DispatchResponse(
        incident=_fetch_incident_detail(db, incident.id),
        dispatch_message=dispatch_summary,
        audio_wav_base64=audio_wav_base64,
        rf_gateway_offline=rf_gateway_offline,
    )


@router.get("/{incident_id}/nearest-responders", response_model=NearestRespondersResponse)
def get_nearest_responders(
    incident_id: uuid.UUID,
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
    limit: Annotated[int, Query(ge=1, le=20)] = 5,
) -> NearestRespondersResponse:
    """Rank active responders by PostGIS `ST_Distance` from their latest GPS beacon."""
    incident = db.get(IncidentReport, incident_id)
    if incident is None:
        raise ApiError(404, "NOT_FOUND", "Incident report not found.")
    if incident.location is None:
        return NearestRespondersResponse(data=[], incident_has_location=False)

    # Window function picks only the single latest beacon (`rn == 1`) per responder...
    ranked_locs = (
        select(
            ResponderLocation.responder_id,
            ResponderLocation.barangay_id,
            ResponderLocation.location,
            ResponderLocation.recorded_at,
            func.row_number()
            .over(
                partition_by=ResponderLocation.responder_id,
                order_by=[ResponderLocation.recorded_at.desc(), ResponderLocation.id.desc()],
            )
            .label("rn"),
        )
        .subquery("ranked_locs")
    )

    # A unit is "busy" while dispatched to a *different* unresolved incident; correlated to the
    # outer `responders` row, newest dispatch first.
    busy = aliased(IncidentReport, name="busy_incident")
    busy_code_expr = (
        select(busy.report_code)
        .where(
            busy.assigned_responder_id == Responder.id,
            busy.status == "dispatched",
            busy.id != incident_id,
        )
        .order_by(busy.dispatched_at.desc().nulls_last())
        .limit(1)
        .scalar_subquery()
        .label("busy_report_code")
    )

    # ...then PostGIS `ST_Distance` computes spheroid meters on Geography points for active units.
    distance_expr = func.ST_Distance(ranked_locs.c.location, IncidentReport.location).label(
        "distance_meters"
    )
    rows = (
        db.execute(
            select(
                Responder.id.label("responder_id"),
                Responder.call_sign,
                Responder.display_name,
                Responder.team_type,
                Responder.is_registered,
                busy_code_expr,
                distance_expr,
                func.ST_Y(cast(ranked_locs.c.location, Geometry)).label("lat"),
                func.ST_X(cast(ranked_locs.c.location, Geometry)).label("lng"),
                Barangay.name.label("barangay_name"),
                ranked_locs.c.recorded_at,
            )
            .join(ranked_locs, ranked_locs.c.responder_id == Responder.id)
            .join(IncidentReport, IncidentReport.id == incident_id)
            .outerjoin(Barangay, ranked_locs.c.barangay_id == Barangay.id)
            .where(ranked_locs.c.rn == 1, Responder.is_active.is_(True))
            .order_by(distance_expr.asc())
            .limit(limit)
        )
        .mappings()
        .all()
    )

    data = [
        NearestResponderOut(
            responder_id=row["responder_id"],
            call_sign=row["call_sign"],
            display_name=row["display_name"],
            team_type=row["team_type"],
            is_registered=row["is_registered"],
            busy_report_code=row["busy_report_code"],
            distance_meters=round(float(row["distance_meters"]), 1),
            distance_km=round(float(row["distance_meters"]) / 1000.0, 2),
            lat=float(row["lat"]),
            lng=float(row["lng"]),
            barangay_name=row["barangay_name"],
            recorded_at=row["recorded_at"],
        )
        for row in rows
    ]
    return NearestRespondersResponse(data=data, incident_has_location=True)


@router.get("/{incident_id}/notes", response_model=IncidentNotesListResponse)
def list_incident_notes(
    incident_id: uuid.UUID,
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> IncidentNotesListResponse:
    """List chronological operational notes for an incident report."""
    if db.get(IncidentReport, incident_id) is None:
        raise ApiError(404, "NOT_FOUND", "Incident report not found.")
    return IncidentNotesListResponse(data=_fetch_notes(db, incident_id))


@router.post("/{incident_id}/notes", response_model=IncidentNoteOut, status_code=201)
def add_incident_note(
    incident_id: uuid.UUID,
    payload: IncidentNoteCreateRequest,
    user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> JSONResponse:
    """Append an operational note to an incident report (`201 Created` + `Location`)."""
    if db.get(IncidentReport, incident_id) is None:
        raise ApiError(404, "NOT_FOUND", "Incident report not found.")

    cleaned = payload.note.strip()
    if not cleaned:
        raise ApiError(422, "VALIDATION_ERROR", "Operational note cannot be blank.")

    note = IncidentNote(incident_report_id=incident_id, user_id=user.id, note=cleaned)
    db.add(note)
    db.commit()
    db.refresh(note)

    out = IncidentNoteOut(
        id=note.id,
        incident_report_id=note.incident_report_id,
        user_id=note.user_id,
        author_username=user.username,
        author_full_name=user.full_name,
        note=note.note,
        created_at=note.created_at,
    )
    return JSONResponse(
        status_code=201,
        content=out.model_dump(mode="json"),
        headers={"Location": f"/api/v1/incident-reports/{incident_id}/notes/{note.id}"},
    )
