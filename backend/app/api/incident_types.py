"""Dynamic Incident Type CRUD endpoints (`/api/v1/incident-types/*`) (B2, US-06)."""

from __future__ import annotations

from typing import Annotated, Any

from fastapi import APIRouter, Depends, Query, Response
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import func, or_, select
from sqlalchemy.orm import Session

from app.core.errors import ApiError
from app.core.pagination import ListParams, build_list_response, get_list_params, resolve_sort_column
from app.core.security import require_admin, require_auth
from app.db.models import IncidentReport, IncidentType, User
from app.db.session import get_db
from app.radio.protocol import normalize_incident_type_name
from app.services.qr_catalog import bump_catalog_version

router = APIRouter(prefix="/api/v1/incident-types", tags=["Incident Types"])


class IncidentTypeOut(BaseModel):
    """Serialized incident type record."""

    model_config = ConfigDict(from_attributes=True)

    id: int
    name: str
    description: str | None
    color_hex: str
    is_system: bool
    is_active: bool


class IncidentTypeListResponse(BaseModel):
    """Paginated incident type list envelope."""

    data: list[IncidentTypeOut]
    meta: dict[str, int]


class IncidentTypeCreateRequest(BaseModel):
    """Payload to create a custom 1..24 char printable ASCII incident type."""

    name: str = Field(min_length=1, max_length=24)
    description: str | None = Field(default=None, max_length=300)
    color_hex: str = Field(pattern=r"^#[0-9A-Fa-f]{6}$")


class IncidentTypeUpdateRequest(BaseModel):
    """Partial update payload (`name` is immutable once created)."""

    # `extra="forbid"` rejects any attempt to rename `name` after creation (`422`),
    # keeping RF wire labels consistent across synced and unsynced mobile phones.
    model_config = ConfigDict(extra="forbid")

    description: str | None = Field(default=None, max_length=300)
    color_hex: str | None = Field(default=None, pattern=r"^#[0-9A-Fa-f]{6}$")
    is_active: bool | None = None


@router.get("", response_model=IncidentTypeListResponse)
def list_incident_types(
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
    params: Annotated[ListParams, Depends(get_list_params)],
    is_active: Annotated[bool | None, Query()] = None,
) -> dict[str, Any]:
    """List incident types (5 protected system defaults + custom types)."""
    filters = []
    if is_active is not None:
        filters.append(IncidentType.is_active == is_active)
    if params.q:
        pattern = f"%{params.q}%"
        filters.append(
            or_(IncidentType.name.ilike(pattern), IncidentType.description.ilike(pattern))
        )

    total = int(db.scalar(select(func.count()).select_from(IncidentType).where(*filters)) or 0)
    # Default order pins the 5 protected system defaults first, then custom types by ID.
    if params.sort:
        order_clauses = [
            resolve_sort_column(
                params.sort,
                {
                    "id": IncidentType.id,
                    "name": IncidentType.name,
                    "is_system": IncidentType.is_system,
                    "is_active": IncidentType.is_active,
                },
                IncidentType.id.asc(),
            )
        ]
    else:
        order_clauses = [IncidentType.is_system.desc(), IncidentType.id.asc()]

    rows = db.scalars(
        select(IncidentType)
        .where(*filters)
        .order_by(*order_clauses)
        .offset(params.offset)
        .limit(params.limit)
    ).all()
    data = [IncidentTypeOut.model_validate(row).model_dump(mode="json") for row in rows]
    return build_list_response(data, total=total, page=params.page, limit=params.limit)


@router.get("/{type_id}", response_model=IncidentTypeOut)
def get_incident_type(
    type_id: int,
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> IncidentTypeOut:
    """Fetch a single incident type by ID."""
    item = db.get(IncidentType, type_id)
    if item is None:
        raise ApiError(404, "NOT_FOUND", "Incident type not found.")
    return IncidentTypeOut.model_validate(item)


@router.post("", response_model=IncidentTypeOut, status_code=201)
def create_incident_type(
    payload: IncidentTypeCreateRequest,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> JSONResponse:
    """Create a custom 1..24 char incident type and bump `catalog_version` (`Admin`)."""
    # Enforce 1..24 char ASCII RF rules and resolve legacy 3-char aliases (e.g. FRE -> Fire)
    # so creating "FRE" collides cleanly with the existing "Fire" default (`409 Conflict`).
    normalized = normalize_incident_type_name(payload.name)
    if normalized is None:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "Incident type name must be 1..24 single-line printable ASCII chars "
            "without |, [, or ].",
            details=[{"field": "name", "message": "Invalid incident type name."}],
        )

    canonical_name = str(normalized)
    existing = db.scalar(
        select(IncidentType).where(func.lower(IncidentType.name) == canonical_name.lower())
    )
    if existing is not None:
        raise ApiError(409, "CONFLICT", f"Incident type '{canonical_name}' already exists.")

    item = IncidentType(
        name=canonical_name,
        description=payload.description.strip() if payload.description else None,
        color_hex=payload.color_hex.upper(),
        is_system=False,
        is_active=True,
    )
    db.add(item)
    # Flush to obtain ID and bump `catalog_version` in the same atomic transaction so
    # Shared Catalog Sync QRs immediately reflect the new type.
    db.flush()
    bump_catalog_version(db)
    db.commit()
    db.refresh(item)

    body = IncidentTypeOut.model_validate(item).model_dump(mode="json")
    return JSONResponse(
        status_code=201,
        content=body,
        headers={"Location": f"/api/v1/incident-types/{item.id}"},
    )


@router.patch("/{type_id}", response_model=IncidentTypeOut)
def update_incident_type(
    type_id: int,
    payload: IncidentTypeUpdateRequest,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> IncidentTypeOut:
    """Update description, color, or active status (`name` is immutable; `is_system` protected)."""
    item = db.get(IncidentType, type_id)
    if item is None:
        raise ApiError(404, "NOT_FOUND", "Incident type not found.")

    # Protect the 5 baseline defaults from deactivation so Web & fresh APKs stay aligned.
    if item.is_system and payload.is_active is False:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "Baseline system incident types cannot be deactivated.",
        )

    # Track actual field edits so empty PATCH payloads don't unnecessarily bump QR version.
    changed = False
    if "description" in payload.model_fields_set:
        item.description = payload.description.strip() if payload.description else None
        changed = True
    if payload.color_hex is not None:
        item.color_hex = payload.color_hex.upper()
        changed = True
    if payload.is_active is not None:
        item.is_active = payload.is_active
        changed = True

    if changed:
        bump_catalog_version(db)
    db.commit()
    db.refresh(item)
    return IncidentTypeOut.model_validate(item)


@router.delete("/{type_id}", status_code=204)
def delete_incident_type(
    type_id: int,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> Response:
    """Hard-delete an unused custom incident type (`422` if `is_system`, `409` if referenced)."""
    item = db.get(IncidentType, type_id)
    if item is None:
        raise ApiError(404, "NOT_FOUND", "Incident type not found.")
    if item.is_system:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "Baseline system incident types cannot be deleted.",
        )

    # Only unused custom types may be hard-deleted; referenced types must use soft-deactivate
    # via PATCH (`is_active=false`) so historical incident reports never lose their category.
    ref_count = int(
        db.scalar(
            select(func.count())
            .select_from(IncidentReport)
            .where(IncidentReport.incident_type_id == item.id)
        )
        or 0
    )
    if ref_count > 0:
        raise ApiError(
            409,
            "CONFLICT",
            "Cannot delete an incident type referenced by existing reports; "
            "soft-deactivate it via PATCH instead.",
        )

    db.delete(item)
    bump_catalog_version(db)
    db.commit()
    return Response(status_code=204)
