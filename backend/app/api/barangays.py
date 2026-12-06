"""San Fernando Barangay GIS reference endpoints (`/api/v1/barangays/*`) (B2, D2).

The 24 official PSGC polygons are seeded reference data: read-only for everyone, with the
admin allowed to correct only `name` and `area_km2` (no create, delete, or polygon edits).
"""

from __future__ import annotations

import json
from datetime import datetime
from typing import Annotated, Any

from fastapi import APIRouter, Depends, Query
from geoalchemy2 import Geometry
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import cast, func, or_, select
from sqlalchemy.orm import Session

from app.core.errors import ApiError
from app.core.pagination import (
    ListParams,
    build_list_response,
    get_list_params,
    resolve_sort_column,
)
from app.core.security import require_admin, require_auth
from app.db.models import Barangay, User
from app.db.session import get_db

router = APIRouter(prefix="/api/v1/barangays", tags=["Barangays"])


class BarangayOut(BaseModel):
    """Serialized San Fernando barangay with centroid and optional GeoJSON polygon."""

    id: int
    psgc_code: str | None
    name: str
    area_km2: float | None
    centroid_lat: float
    centroid_lng: float
    geometry: dict[str, Any] | None = None
    created_at: datetime


class BarangayListResponse(BaseModel):
    """Paginated barangay list envelope."""

    data: list[BarangayOut]
    meta: dict[str, int]


class BarangayUpdateRequest(BaseModel):
    """Partial update payload: only `name` and `area_km2` are editable."""

    # `extra="forbid"` rejects attempts to change `psgc_code` or the boundary polygon (`422`).
    model_config = ConfigDict(extra="forbid")

    name: str | None = Field(default=None, min_length=1, max_length=120)
    area_km2: float | None = Field(default=None, gt=0)


def _fetch_barangay_out(db: Session, barangay_id: int, include_geometry: bool) -> BarangayOut:
    # Cast Geography -> Geometry so PostGIS ST_Y/ST_X can extract lat/lng cleanly.
    cols = [
        Barangay.id,
        Barangay.psgc_code,
        Barangay.name,
        Barangay.area_km2,
        func.ST_Y(cast(Barangay.centroid, Geometry)).label("centroid_lat"),
        func.ST_X(cast(Barangay.centroid, Geometry)).label("centroid_lng"),
        Barangay.created_at,
    ]
    # Skip full polygon serialization unless requested so dropdown lists stay fast.
    if include_geometry:
        cols.append(func.ST_AsGeoJSON(Barangay.boundary).label("geojson"))

    row = db.execute(select(*cols).where(Barangay.id == barangay_id)).mappings().first()
    if row is None:
        raise ApiError(404, "NOT_FOUND", "Barangay not found.")

    geom = json.loads(row["geojson"]) if include_geometry and row["geojson"] else None
    return BarangayOut(
        id=row["id"],
        psgc_code=row["psgc_code"],
        name=row["name"],
        area_km2=row["area_km2"],
        centroid_lat=float(row["centroid_lat"]),
        centroid_lng=float(row["centroid_lng"]),
        geometry=geom,
        created_at=row["created_at"],
    )


@router.get("", response_model=BarangayListResponse)
def list_barangays(
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
    params: Annotated[ListParams, Depends(get_list_params)],
    include_geometry: Annotated[bool, Query()] = False,
) -> dict[str, Any]:
    """List San Fernando barangays (optionally including full GeoJSON boundary polygons)."""
    filters = []
    if params.q:
        pattern = f"%{params.q}%"
        filters.append(or_(Barangay.name.ilike(pattern), Barangay.psgc_code.ilike(pattern)))

    total = int(db.scalar(select(func.count()).select_from(Barangay).where(*filters)) or 0)
    order_expr = resolve_sort_column(
        params.sort,
        {
            "name": Barangay.name,
            "area_km2": Barangay.area_km2,
            "psgc_code": Barangay.psgc_code,
            "created_at": Barangay.created_at,
        },
        Barangay.name.asc(),
    )

    cols = [
        Barangay.id,
        Barangay.psgc_code,
        Barangay.name,
        Barangay.area_km2,
        func.ST_Y(cast(Barangay.centroid, Geometry)).label("centroid_lat"),
        func.ST_X(cast(Barangay.centroid, Geometry)).label("centroid_lng"),
        Barangay.created_at,
    ]
    if include_geometry:
        cols.append(func.ST_AsGeoJSON(Barangay.boundary).label("geojson"))

    rows = (
        db.execute(
            select(*cols)
            .where(*filters)
            .order_by(order_expr)
            .offset(params.offset)
            .limit(params.limit)
        )
        .mappings()
        .all()
    )
    data = [
        BarangayOut(
            id=row["id"],
            psgc_code=row["psgc_code"],
            name=row["name"],
            area_km2=row["area_km2"],
            centroid_lat=float(row["centroid_lat"]),
            centroid_lng=float(row["centroid_lng"]),
            geometry=json.loads(row["geojson"]) if include_geometry and row["geojson"] else None,
            created_at=row["created_at"],
        ).model_dump(mode="json")
        for row in rows
    ]
    return build_list_response(data, total=total, page=params.page, limit=params.limit)


@router.get("/{barangay_id}", response_model=BarangayOut)
def get_barangay(
    barangay_id: int,
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> BarangayOut:
    """Fetch a single barangay with its GeoJSON MultiPolygon boundary."""
    return _fetch_barangay_out(db, barangay_id, include_geometry=True)


def _ensure_unique_name(db: Session, name: str, exclude_id: int) -> None:
    stmt = select(Barangay).where(
        func.lower(Barangay.name) == name.lower(), Barangay.id != exclude_id
    )
    if db.scalar(stmt) is not None:
        raise ApiError(409, "CONFLICT", f"Barangay '{name}' already exists.")


@router.patch("/{barangay_id}", response_model=BarangayOut)
def update_barangay(
    barangay_id: int,
    payload: BarangayUpdateRequest,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> BarangayOut:
    """Correct a barangay's `name` or `area_km2` (Admin-only; boundary and PSGC are fixed)."""
    barangay = db.get(Barangay, barangay_id)
    if barangay is None:
        raise ApiError(404, "NOT_FOUND", "Barangay not found.")

    if payload.name is not None:
        new_name = payload.name.strip()
        if not new_name:
            raise ApiError(422, "VALIDATION_ERROR", "Barangay name cannot be blank.")
        _ensure_unique_name(db, new_name, exclude_id=barangay_id)
        barangay.name = new_name
    if payload.area_km2 is not None:
        barangay.area_km2 = payload.area_km2

    db.commit()
    return _fetch_barangay_out(db, barangay_id, include_geometry=True)
