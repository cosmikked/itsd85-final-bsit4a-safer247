"""System settings & Shared Catalog Sync QR endpoints (`/api/v1/settings/*`)."""

from __future__ import annotations

from typing import Annotated, Any

from fastapi import APIRouter, Depends
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy.orm import Session

from app.core.security import require_admin, require_auth
from app.db.models import User
from app.db.session import get_db
from app.services.qr_catalog import (
    build_catalog_qr_payload,
    bump_catalog_version,
    read_runtime_settings,
    upsert_setting,
)

router = APIRouter(prefix="/api/v1/settings", tags=["Settings"])


class SystemSettingsOut(BaseModel):
    """Operational HQ coordinates, radio timing defaults, and catalog version."""

    hq_latitude: float
    hq_longitude: float
    tx_delay_ms: int
    beacon_interval_sec: int
    catalog_version: int
    rf_network_source: str


class SystemSettingsUpdateRequest(BaseModel):
    """Admin settings update payload (AX.25 source stays fixed to `S247`)."""

    # `extra="forbid"` ensures `rf_network_source` / `catalog_version` cannot be overwritten.
    model_config = ConfigDict(extra="forbid")

    hq_latitude: float | None = Field(default=None, ge=-90.0, le=90.0)
    hq_longitude: float | None = Field(default=None, ge=-180.0, le=180.0)
    tx_delay_ms: int | None = Field(default=None, ge=100, le=2000)
    beacon_interval_sec: int | None = Field(default=None, ge=60, le=3600)


class QrPayloadResponse(BaseModel):
    """Canonical `S247:1` QR payload rendered client-side in React."""

    qr_text: str
    catalog_version: int
    data: dict[str, Any]


@router.get("", response_model=SystemSettingsOut)
def get_system_settings(
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> SystemSettingsOut:
    """Read current HQ coordinates, RF timing defaults, and catalog version."""
    return SystemSettingsOut(**read_runtime_settings(db))


@router.patch("", response_model=SystemSettingsOut)
def update_system_settings(
    payload: SystemSettingsUpdateRequest,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> SystemSettingsOut:
    """Update HQ coordinates or radio timing defaults (`Admin`-only)."""
    if payload.hq_latitude is not None:
        upsert_setting(db, "hq_latitude", payload.hq_latitude)
    if payload.hq_longitude is not None:
        upsert_setting(db, "hq_longitude", payload.hq_longitude)

    # Only radio timing changes affect mobile QRs, so HQ map pin edits do not bump version.
    radio_changed = False
    if payload.tx_delay_ms is not None:
        upsert_setting(db, "tx_delay_ms", payload.tx_delay_ms)
        radio_changed = True
    if payload.beacon_interval_sec is not None:
        upsert_setting(db, "beacon_interval_sec", payload.beacon_interval_sec)
        radio_changed = True

    if radio_changed:
        bump_catalog_version(db)

    db.commit()
    return SystemSettingsOut(**read_runtime_settings(db))


@router.get("/catalog-qr", response_model=QrPayloadResponse)
def get_shared_catalog_qr(
    # Readable by both admin and dispatcher so any radio operator at HQ can show the QR.
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> QrPayloadResponse:
    """Generate the Shared Catalog Sync QR (`S247:1`, `t: catalog`) for mobile updates."""
    return QrPayloadResponse(**build_catalog_qr_payload(db))
