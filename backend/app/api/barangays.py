"""San Fernando Barangay GIS Reference endpoints (`/api/v1/barangays/*`) (B2, D2)."""

from __future__ import annotations

import json
from datetime import datetime
from typing import Annotated, Any

from fastapi import APIRouter, Depends, Query, Response
from fastapi.responses import JSONResponse
from geoalchemy2 import Geometry
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import cast, func, or_, select, text
from sqlalchemy.orm import Session

from app.core.errors import ApiError
from app.core.pagination import ListParams, build_list_response, get_list_params, resolve_sort_column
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


class BarangayCreateRequest(BaseModel):
    """Payload to create a barangay with a GeoJSON Polygon/MultiPolygon."""

    name: str = Field(min_length=1, max_length=120)
    psgc_code: str | None = Field(default=None, max_length=32)
    area_km2: float | None = Field(default=None, gt=0)
    geometry: dict[str, Any]


class BarangayUpdateRequest(BaseModel):
    """Partial update payload for a barangay."""

    model_config = ConfigDict(extra="forbid")

    name: str | None = Field(default=None, min_length=1, max_length=120)
    psgc_code: str | None = Field(default=None, max_length=32)
    area_km2: float | None = Field(default=None, gt=0)
    geometry: dict[str, Any] | None = None


def _validate_geojson_polygon(geometry: dict[str, Any]) -> str:
    # Accept standard Polygon or MultiPolygon GeoJSON; PostGIS upgrades Polygon via ST_Multi.
    geom_type = geometry.get("type")
    coords = geometry.get("coordinates")
    if geom_type not in ("Polygon", "MultiPolygon") or not isinstance(coords, list) or not coords:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "Geometry must be a valid GeoJSON Polygon or MultiPolygon.",
            details=[{"field": "geometry", "message": "Invalid GeoJSON polygon structure."}],
        )
    return json.dumps(geometry)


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


def _ensure_unique_barangay(
    db: Session,
    name: str | None,
    psgc_code: str | None,
    exclude_id: int | None = None,
) -> None:
    if name is not None:
        stmt = select(Barangay).where(func.lower(Barangay.name) == name.lower())
        if exclude_id is not None:
            stmt = stmt.where(Barangay.id != exclude_id)
        if db.scalar(stmt) is not None:
            raise ApiError(409, "CONFLICT", f"Barangay '{name}' already exists.")
    if psgc_code is not None:
        stmt = select(Barangay).where(Barangay.psgc_code == psgc_code)
        if exclude_id is not None:
            stmt = stmt.where(Barangay.id != exclude_id)
        if db.scalar(stmt) is not None:
            raise ApiError(409, "CONFLICT", f"PSGC code '{psgc_code}' already exists.")


@router.post("", response_model=BarangayOut, status_code=201)
def create_barangay(
    payload: BarangayCreateRequest,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> JSONResponse:
    """Create a new barangay polygon (`201 Created` + `Location`, Admin-only)."""
    name = payload.name.strip()
    psgc_code = payload.psgc_code.strip() if payload.psgc_code and payload.psgc_code.strip() else None
    if not name:
        raise ApiError(422, "VALIDATION_ERROR", "Barangay name cannot be blank.")

    _ensure_unique_barangay(db, name=name, psgc_code=psgc_code)
    geojson_str = _validate_geojson_polygon(payload.geometry)

    # Compute area_km2 from WGS84 geography meters squared when the caller omits it.
    area_expr = (
        ":area_km2"
        if payload.area_km2 is not None
        else "round((ST_Area(ST_SetSRID(ST_Multi(ST_GeomFromGeoJSON(:geojson)), 4326)"
        "::geography) / 1000000.0)::numeric, 2)::double precision"
    )
    # Use PostGIS directly to normalize Polygon -> MultiPolygon and derive the centroid.
    sql = text(
        f"""
        INSERT INTO barangays (psgc_code, name, area_km2, boundary, centroid)
        VALUES (
            :psgc_code,
            :name,
            {area_expr},
            ST_SetSRID(ST_Multi(ST_GeomFromGeoJSON(:geojson)), 4326),
            ST_Centroid(ST_SetSRID(ST_Multi(ST_GeomFromGeoJSON(:geojson)), 4326))::geography
        )
        RETURNING id
        """
    )
    params: dict[str, Any] = {"psgc_code": psgc_code, "name": name, "geojson": geojson_str}
    if payload.area_km2 is not None:
        params["area_km2"] = payload.area_km2

    try:
        new_id = int(db.execute(sql, params).scalar_one())
        db.commit()
    except Exception as exc:
        db.rollback()
        raise ApiError(422, "VALIDATION_ERROR", "Invalid GeoJSON polygon geometry.") from exc

    out = _fetch_barangay_out(db, new_id, include_geometry=True)
    return JSONResponse(
        status_code=201,
        content=out.model_dump(mode="json"),
        headers={"Location": f"/api/v1/barangays/{new_id}"},
    )


@router.patch("/{barangay_id}", response_model=BarangayOut)
def update_barangay(
    barangay_id: int,
    payload: BarangayUpdateRequest,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> BarangayOut:
    """Update a barangay's metadata or boundary polygon (Admin-only)."""
    barangay = db.get(Barangay, barangay_id)
    if barangay is None:
        raise ApiError(404, "NOT_FOUND", "Barangay not found.")

    new_name = payload.name.strip() if payload.name is not None else None
    if new_name is not None and not new_name:
        raise ApiError(422, "VALIDATION_ERROR", "Barangay name cannot be blank.")
    new_psgc = (
        payload.psgc_code.strip() if payload.psgc_code and payload.psgc_code.strip() else None
    )
    _ensure_unique_barangay(
        db,
        name=new_name,
        psgc_code=new_psgc if "psgc_code" in payload.model_fields_set else None,
        exclude_id=barangay_id,
    )

    if new_name is not None:
        barangay.name = new_name
    if "psgc_code" in payload.model_fields_set:
        barangay.psgc_code = new_psgc
    if payload.area_km2 is not None:
        barangay.area_km2 = payload.area_km2
    db.flush()

    if payload.geometry is not None:
        geojson_str = _validate_geojson_polygon(payload.geometry)
        try:
            db.execute(
                text(
                    """
                    UPDATE barangays
                    SET boundary = ST_SetSRID(ST_Multi(ST_GeomFromGeoJSON(:geojson)), 4326),
                        centroid = ST_Centroid(
                            ST_SetSRID(ST_Multi(ST_GeomFromGeoJSON(:geojson)), 4326)
                        )::geography
                    WHERE id = :barangay_id
                    """
                ),
                {"geojson": geojson_str, "barangay_id": barangay_id},
            )
        except Exception as exc:
            db.rollback()
            raise ApiError(422, "VALIDATION_ERROR", "Invalid GeoJSON polygon geometry.") from exc

    db.commit()
    return _fetch_barangay_out(db, barangay_id, include_geometry=True)


@router.delete("/{barangay_id}", status_code=204)
def delete_barangay(
    barangay_id: int,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> Response:
    """Delete a barangay record (`204 No Content`, Admin-only)."""
    barangay = db.get(Barangay, barangay_id)
    if barangay is None:
        raise ApiError(404, "NOT_FOUND", "Barangay not found.")
    db.delete(barangay)
    db.commit()
    return Response(status_code=204)
