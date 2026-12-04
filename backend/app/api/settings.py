"""System settings endpoints (`/api/v1/settings`): HQ coordinates and web-side TX delay."""

from __future__ import annotations

from typing import Annotated, Any

from fastapi import APIRouter, Depends
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy.orm import Session

from app.core.security import require_admin, require_auth
from app.db.models import User
from app.db.session import get_db
from app.services.qr_catalog import read_runtime_settings, upsert_setting

router = APIRouter(prefix="/api/v1/settings", tags=["Settings"])


class SystemSettingsOut(BaseModel):
    """Operational HQ coordinates, web-side TX delay, and the fixed AX.25 network source."""

    hq_latitude: float
    hq_longitude: float
    tx_delay_ms: int
    rf_network_source: str


class SystemSettingsUpdateRequest(BaseModel):
    """Admin settings update payload (AX.25 source stays fixed to `S247`)."""

    # `extra="forbid"` ensures `rf_network_source` cannot be overwritten.
    model_config = ConfigDict(extra="forbid")

    hq_latitude: float | None = Field(default=None, ge=-90.0, le=90.0)
    hq_longitude: float | None = Field(default=None, ge=-180.0, le=180.0)
    tx_delay_ms: int | None = Field(default=None, ge=100, le=2000)


class QrPayloadResponse(BaseModel):
    """Canonical `S247:1` QR payload rendered client-side in React."""

    qr_text: str
    data: dict[str, Any]


@router.get("", response_model=SystemSettingsOut)
def get_system_settings(
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> SystemSettingsOut:
    """Read current HQ coordinates and web-side TX delay."""
    return SystemSettingsOut(**read_runtime_settings(db))


@router.patch("", response_model=SystemSettingsOut)
def update_system_settings(
    payload: SystemSettingsUpdateRequest,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> SystemSettingsOut:
    """Update HQ coordinates or TX delay (`Admin`-only)."""
    if payload.hq_latitude is not None:
        upsert_setting(db, "hq_latitude", payload.hq_latitude)
    if payload.hq_longitude is not None:
        upsert_setting(db, "hq_longitude", payload.hq_longitude)
    if payload.tx_delay_ms is not None:
        upsert_setting(db, "tx_delay_ms", payload.tx_delay_ms)

    db.commit()
    return SystemSettingsOut(**read_runtime_settings(db))
