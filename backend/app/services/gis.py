"""Shared PostGIS spatial helpers used across RF ingestion and API routers."""

from __future__ import annotations

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.db.models import Barangay


def resolve_barangay_by_point(db: Session, lat: float, lng: float) -> Barangay | None:
    """Resolve the San Fernando barangay containing `(lat, lng)` via PostGIS `ST_Contains`."""
    # PostGIS expects `(longitude, latitude)` order (`X, Y`) in SRID 4326.
    return db.scalar(
        select(Barangay)
        .where(
            func.ST_Contains(
                Barangay.boundary,
                func.ST_SetSRID(func.ST_MakePoint(lng, lat), 4326),
            )
        )
        .limit(1)
    )
