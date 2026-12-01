"""Field Responder Registry, Onboarding QR & GPS Tracking endpoints (`/api/v1/responders/*`)."""

from __future__ import annotations

import uuid
from collections import defaultdict
from datetime import datetime
from typing import Annotated, Any

from fastapi import APIRouter, Depends, Query, Response
from fastapi.responses import JSONResponse
from geoalchemy2 import Geometry
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import cast, func, or_, select
from sqlalchemy.orm import Session

from app.api.settings import QrPayloadResponse
from app.core.errors import ApiError
from app.core.pagination import ListParams, build_list_response, get_list_params, resolve_sort_column
from app.core.security import require_admin, require_auth
from app.db.models import Barangay, Responder, ResponderLocation, User
from app.db.session import get_db
from app.radio.codecs.safer_tag import MAX_SENDER_LENGTH, validate_ascii_line
from app.services.qr_catalog import build_onboarding_qr_payload

router = APIRouter(prefix="/api/v1/responders", tags=["Responders"])

_FORBIDDEN_CALL_SIGN_CHARS = set("|[]\r\n")


class LocationSnapshotOut(BaseModel):
    """GPS point snapshot with optional resolved barangay."""

    lat: float
    lng: float
    barangay_id: int | None = None
    barangay_name: str | None = None
    recorded_at: datetime


class ResponderOut(BaseModel):
    """Serialized responder profile with assigned barangay and latest beacon fix."""

    id: uuid.UUID
    call_sign: str
    display_name: str | None
    team_type: str
    assigned_barangay_id: int | None
    assigned_barangay_name: str | None
    is_registered: bool
    is_active: bool
    onboarded_by_user_id: uuid.UUID | None
    last_seen_at: datetime | None
    latest_location: LocationSnapshotOut | None
    created_at: datetime
    updated_at: datetime


class ResponderListResponse(BaseModel):
    """Paginated responders list envelope."""

    data: list[ResponderOut]
    meta: dict[str, int]


class ResponderTrailPointOut(BaseModel):
    """Single chronological breadcrumb point for Map View polyline trails."""

    lat: float
    lng: float
    barangay_name: str | None
    recorded_at: datetime


class ResponderTrackingItemOut(BaseModel):
    """Active responder live position + recent GPS breadcrumb trail."""

    id: uuid.UUID
    call_sign: str
    display_name: str | None
    team_type: str
    is_registered: bool
    is_active: bool
    last_seen_at: datetime | None
    latest_location: LocationSnapshotOut | None
    trail: list[ResponderTrailPointOut]


class ResponderTrackingResponse(BaseModel):
    """Tracking response envelope for Map View."""

    data: list[ResponderTrackingItemOut]


class ResponderLocationHistoryItemOut(BaseModel):
    """Historical `[BCN]` GPS location record."""

    id: int
    responder_id: uuid.UUID
    lat: float
    lng: float
    barangay_id: int | None
    barangay_name: str | None
    received_message_id: uuid.UUID | None
    recorded_at: datetime
    received_at: datetime


class ResponderLocationListResponse(BaseModel):
    """Paginated responder location history envelope."""

    data: list[ResponderLocationHistoryItemOut]
    meta: dict[str, int]


class ResponderCreateRequest(BaseModel):
    """Payload to onboard a field responder (Admin-only)."""

    call_sign: str = Field(min_length=1, max_length=MAX_SENDER_LENGTH)
    display_name: str | None = Field(default=None, max_length=120)
    team_type: str = Field(default="General", min_length=1, max_length=60)
    assigned_barangay_id: int | None = None
    is_registered: bool = True
    is_active: bool = True


class ResponderUpdateRequest(BaseModel):
    """Partial update payload (`call_sign` is immutable once created)."""

    model_config = ConfigDict(extra="forbid")

    display_name: str | None = Field(default=None, max_length=120)
    team_type: str | None = Field(default=None, min_length=1, max_length=60)
    assigned_barangay_id: int | None = None
    is_registered: bool | None = None
    is_active: bool | None = None


def _normalize_call_sign(raw: str) -> str:
    # Normalize to UPPERCASE trimmed so `fire-01` and `FIRE-01` never split into two units.
    cleaned = raw.strip().upper()
    if not cleaned or len(cleaned) > MAX_SENDER_LENGTH:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            f"Call sign must be 1..{MAX_SENDER_LENGTH} characters.",
            details=[{"field": "call_sign", "message": "Invalid call sign length."}],
        )
    # Reject non-ASCII/newlines/delimiters so the call sign fits `[TAG|<SENDER>]` safely.
    try:
        validate_ascii_line(cleaned, "Call sign")
    except ValueError as exc:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            str(exc),
            details=[{"field": "call_sign", "message": str(exc)}],
        ) from exc
    if any(ch in _FORBIDDEN_CALL_SIGN_CHARS for ch in cleaned):
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "Call sign cannot contain |, [, ], CR, or LF.",
            details=[{"field": "call_sign", "message": "Forbidden delimiter character."}],
        )
    return cleaned


def _fetch_latest_locations(
    db: Session, responder_ids: list[uuid.UUID]
) -> dict[uuid.UUID, LocationSnapshotOut]:
    if not responder_ids:
        return {}
    # Use PostgreSQL `DISTINCT ON (responder_id)` to fetch every responder's newest GPS fix
    # in one round-trip instead of running N separate queries for a page of responders.
    rows = (
        db.execute(
            select(
                ResponderLocation.responder_id,
                func.ST_Y(cast(ResponderLocation.location, Geometry)).label("lat"),
                func.ST_X(cast(ResponderLocation.location, Geometry)).label("lng"),
                ResponderLocation.barangay_id,
                Barangay.name.label("barangay_name"),
                ResponderLocation.recorded_at,
            )
            .outerjoin(Barangay, ResponderLocation.barangay_id == Barangay.id)
            .where(ResponderLocation.responder_id.in_(responder_ids))
            .distinct(ResponderLocation.responder_id)
            .order_by(
                ResponderLocation.responder_id,
                ResponderLocation.recorded_at.desc(),
                ResponderLocation.id.desc(),
            )
        )
        .mappings()
        .all()
    )
    return {
        row["responder_id"]: LocationSnapshotOut(
            lat=float(row["lat"]),
            lng=float(row["lng"]),
            barangay_id=row["barangay_id"],
            barangay_name=row["barangay_name"],
            recorded_at=row["recorded_at"],
        )
        for row in rows
    }


def _serialize_responders(db: Session, rows: list[Any]) -> list[ResponderOut]:
    ids = [row["Responder"].id for row in rows]
    latest_map = _fetch_latest_locations(db, ids)
    result: list[ResponderOut] = []
    for row in rows:
        resp: Responder = row["Responder"]
        result.append(
            ResponderOut(
                id=resp.id,
                call_sign=resp.call_sign,
                display_name=resp.display_name,
                team_type=resp.team_type,
                assigned_barangay_id=resp.assigned_barangay_id,
                assigned_barangay_name=row["assigned_barangay_name"],
                is_registered=resp.is_registered,
                is_active=resp.is_active,
                onboarded_by_user_id=resp.onboarded_by_user_id,
                last_seen_at=resp.last_seen_at,
                latest_location=latest_map.get(resp.id),
                created_at=resp.created_at,
                updated_at=resp.updated_at,
            )
        )
    return result


def _validate_barangay_id(db: Session, barangay_id: int | None) -> None:
    if barangay_id is not None and db.get(Barangay, barangay_id) is None:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            f"Barangay ID {barangay_id} does not exist.",
            details=[{"field": "assigned_barangay_id", "message": "Barangay not found."}],
        )


@router.get("", response_model=ResponderListResponse)
def list_responders(
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
    params: Annotated[ListParams, Depends(get_list_params)],
    is_registered: Annotated[bool | None, Query()] = None,
    is_active: Annotated[bool | None, Query()] = None,
    team_type: Annotated[str | None, Query()] = None,
    assigned_barangay_id: Annotated[int | None, Query()] = None,
) -> dict[str, Any]:
    """List field responders with filters, search, sorting, and latest GPS snapshot."""
    filters = []
    if is_registered is not None:
        filters.append(Responder.is_registered == is_registered)
    if is_active is not None:
        filters.append(Responder.is_active == is_active)
    if team_type and team_type.strip():
        filters.append(func.lower(Responder.team_type) == team_type.strip().lower())
    if assigned_barangay_id is not None:
        filters.append(Responder.assigned_barangay_id == assigned_barangay_id)
    if params.q:
        pattern = f"%{params.q}%"
        filters.append(
            or_(
                Responder.call_sign.ilike(pattern),
                Responder.display_name.ilike(pattern),
                Responder.team_type.ilike(pattern),
            )
        )

    total = int(db.scalar(select(func.count()).select_from(Responder).where(*filters)) or 0)
    order_expr = resolve_sort_column(
        params.sort,
        {
            "call_sign": Responder.call_sign,
            "display_name": Responder.display_name,
            "team_type": Responder.team_type,
            "last_seen_at": Responder.last_seen_at,
            "created_at": Responder.created_at,
        },
        Responder.created_at.desc(),
    )

    rows = (
        db.execute(
            select(Responder, Barangay.name.label("assigned_barangay_name"))
            .outerjoin(Barangay, Responder.assigned_barangay_id == Barangay.id)
            .where(*filters)
            .order_by(order_expr)
            .offset(params.offset)
            .limit(params.limit)
        )
        .mappings()
        .all()
    )
    data = [item.model_dump(mode="json") for item in _serialize_responders(db, rows)]
    return build_list_response(data, total=total, page=params.page, limit=params.limit)


# Registered before `/{responder_id}` so `/tracking` is never parsed as a UUID.
@router.get("/tracking", response_model=ResponderTrackingResponse)
def get_responders_tracking(
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
    active_only: Annotated[bool, Query()] = True,
    trail_limit: Annotated[int, Query(ge=1, le=100)] = 20,
) -> ResponderTrackingResponse:
    """Return live positions and chronological GPS beacon trails for Map View."""
    stmt = select(Responder).order_by(Responder.call_sign.asc())
    if active_only:
        stmt = stmt.where(Responder.is_active.is_(True))
    responders = db.scalars(stmt).all()
    if not responders:
        return ResponderTrackingResponse(data=[])

    responder_ids = [r.id for r in responders]
    loc_rows = (
        db.execute(
            select(
                ResponderLocation.responder_id,
                func.ST_Y(cast(ResponderLocation.location, Geometry)).label("lat"),
                func.ST_X(cast(ResponderLocation.location, Geometry)).label("lng"),
                ResponderLocation.barangay_id,
                Barangay.name.label("barangay_name"),
                ResponderLocation.recorded_at,
            )
            .outerjoin(Barangay, ResponderLocation.barangay_id == Barangay.id)
            .where(ResponderLocation.responder_id.in_(responder_ids))
            .order_by(
                ResponderLocation.responder_id,
                ResponderLocation.recorded_at.desc(),
                ResponderLocation.id.desc(),
            )
        )
        .mappings()
        .all()
    )

    # Query ordered newest-first, keep up to `trail_limit` points per unit, then reverse each
    # slice so Map View polylines draw chronologically from oldest -> newest.
    grouped: dict[uuid.UUID, list[Any]] = defaultdict(list)
    for row in loc_rows:
        bucket = grouped[row["responder_id"]]
        if len(bucket) < trail_limit:
            bucket.append(row)

    items: list[ResponderTrackingItemOut] = []
    for resp in responders:
        recent_desc = grouped.get(resp.id, [])
        latest = None
        if recent_desc:
            top = recent_desc[0]
            latest = LocationSnapshotOut(
                lat=float(top["lat"]),
                lng=float(top["lng"]),
                barangay_id=top["barangay_id"],
                barangay_name=top["barangay_name"],
                recorded_at=top["recorded_at"],
            )
        trail = [
            ResponderTrailPointOut(
                lat=float(pt["lat"]),
                lng=float(pt["lng"]),
                barangay_name=pt["barangay_name"],
                recorded_at=pt["recorded_at"],
            )
            for pt in reversed(recent_desc)
        ]
        items.append(
            ResponderTrackingItemOut(
                id=resp.id,
                call_sign=resp.call_sign,
                display_name=resp.display_name,
                team_type=resp.team_type,
                is_registered=resp.is_registered,
                is_active=resp.is_active,
                last_seen_at=resp.last_seen_at,
                latest_location=latest,
                trail=trail,
            )
        )
    return ResponderTrackingResponse(data=items)


@router.get("/{responder_id}", response_model=ResponderOut)
def get_responder(
    responder_id: uuid.UUID,
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> ResponderOut:
    """Fetch a single responder profile with latest GPS fix."""
    row = (
        db.execute(
            select(Responder, Barangay.name.label("assigned_barangay_name"))
            .outerjoin(Barangay, Responder.assigned_barangay_id == Barangay.id)
            .where(Responder.id == responder_id)
        )
        .mappings()
        .first()
    )
    if row is None:
        raise ApiError(404, "NOT_FOUND", "Responder not found.")
    return _serialize_responders(db, [row])[0]


@router.post("", response_model=ResponderOut, status_code=201)
def create_responder(
    payload: ResponderCreateRequest,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> JSONResponse:
    """Onboard a field responder with an UPPERCASE immutable call sign (`Admin`)."""
    call_sign = _normalize_call_sign(payload.call_sign)
    existing = db.scalar(select(Responder).where(Responder.call_sign == call_sign))
    if existing is not None:
        raise ApiError(409, "CONFLICT", f"Responder call sign '{call_sign}' already exists.")

    _validate_barangay_id(db, payload.assigned_barangay_id)

    responder = Responder(
        call_sign=call_sign,
        display_name=payload.display_name.strip() if payload.display_name else None,
        team_type=payload.team_type.strip() or "General",
        assigned_barangay_id=payload.assigned_barangay_id,
        is_registered=payload.is_registered,
        is_active=payload.is_active,
        onboarded_by_user_id=admin.id,
    )
    db.add(responder)
    db.commit()

    created = get_responder(responder.id, admin, db)
    return JSONResponse(
        status_code=201,
        content=created.model_dump(mode="json"),
        headers={"Location": f"/api/v1/responders/{responder.id}"},
    )


@router.patch("/{responder_id}", response_model=ResponderOut)
def update_responder(
    responder_id: uuid.UUID,
    payload: ResponderUpdateRequest,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> ResponderOut:
    """Edit responder profile, approve unregistered call sign, or deactivate (`call_sign` immutable)."""
    responder = db.get(Responder, responder_id)
    if responder is None:
        raise ApiError(404, "NOT_FOUND", "Responder not found.")

    if "assigned_barangay_id" in payload.model_fields_set:
        _validate_barangay_id(db, payload.assigned_barangay_id)
        responder.assigned_barangay_id = payload.assigned_barangay_id
    if "display_name" in payload.model_fields_set:
        responder.display_name = payload.display_name.strip() if payload.display_name else None
    if payload.team_type is not None:
        cleaned_team = payload.team_type.strip()
        if not cleaned_team:
            raise ApiError(422, "VALIDATION_ERROR", "Team type cannot be blank.")
        responder.team_type = cleaned_team
    if payload.is_registered is not None:
        responder.is_registered = payload.is_registered
        # Record which admin approved an auto-discovered RF call sign (`is_registered: false->true`).
        if payload.is_registered and responder.onboarded_by_user_id is None:
            responder.onboarded_by_user_id = admin.id
    if payload.is_active is not None:
        responder.is_active = payload.is_active

    db.commit()
    return get_responder(responder_id, admin, db)


@router.delete("/{responder_id}", status_code=204)
def delete_responder(
    responder_id: uuid.UUID,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> Response:
    """Delete a responder record (`204 No Content`, Admin-only)."""
    responder = db.get(Responder, responder_id)
    if responder is None:
        raise ApiError(404, "NOT_FOUND", "Responder not found.")
    db.delete(responder)
    db.commit()
    return Response(status_code=204)


@router.get("/{responder_id}/onboarding-qr", response_model=QrPayloadResponse)
def get_responder_onboarding_qr(
    responder_id: uuid.UUID,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> QrPayloadResponse:
    """Generate the Personal Onboarding QR (`S247:1`, `t: onboard`) for a responder."""
    responder = db.get(Responder, responder_id)
    if responder is None:
        raise ApiError(404, "NOT_FOUND", "Responder not found.")
    return QrPayloadResponse(**build_onboarding_qr_payload(db, responder))


@router.get("/{responder_id}/locations", response_model=ResponderLocationListResponse)
def list_responder_locations(
    responder_id: uuid.UUID,
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
    params: Annotated[ListParams, Depends(get_list_params)],
) -> dict[str, Any]:
    """List paginated historical `[BCN]` GPS coordinates for a responder."""
    if db.get(Responder, responder_id) is None:
        raise ApiError(404, "NOT_FOUND", "Responder not found.")

    total = int(
        db.scalar(
            select(func.count())
            .select_from(ResponderLocation)
            .where(ResponderLocation.responder_id == responder_id)
        )
        or 0
    )
    order_expr = resolve_sort_column(
        params.sort,
        {
            "recorded_at": ResponderLocation.recorded_at,
            "received_at": ResponderLocation.received_at,
        },
        ResponderLocation.recorded_at.desc(),
    )

    rows = (
        db.execute(
            select(
                ResponderLocation.id,
                ResponderLocation.responder_id,
                func.ST_Y(cast(ResponderLocation.location, Geometry)).label("lat"),
                func.ST_X(cast(ResponderLocation.location, Geometry)).label("lng"),
                ResponderLocation.barangay_id,
                Barangay.name.label("barangay_name"),
                ResponderLocation.received_message_id,
                ResponderLocation.recorded_at,
                ResponderLocation.received_at,
            )
            .outerjoin(Barangay, ResponderLocation.barangay_id == Barangay.id)
            .where(ResponderLocation.responder_id == responder_id)
            .order_by(order_expr)
            .offset(params.offset)
            .limit(params.limit)
        )
        .mappings()
        .all()
    )
    data = [
        ResponderLocationHistoryItemOut(
            id=row["id"],
            responder_id=row["responder_id"],
            lat=float(row["lat"]),
            lng=float(row["lng"]),
            barangay_id=row["barangay_id"],
            barangay_name=row["barangay_name"],
            received_message_id=row["received_message_id"],
            recorded_at=row["recorded_at"],
            received_at=row["received_at"],
        ).model_dump(mode="json")
        for row in rows
    ]
    return build_list_response(data, total=total, page=params.page, limit=params.limit)
