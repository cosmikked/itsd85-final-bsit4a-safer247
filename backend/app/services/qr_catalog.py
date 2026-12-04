"""System settings accessors and the offline S247:1 Personal Onboarding QR builder."""

from __future__ import annotations

import json
from typing import Any

from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.db.models import Responder, SystemSetting
from app.radio.protocol import SAFER247_NETWORK_SOURCE

QR_MAGIC_PREFIX = "S247:1:"


def get_setting_value(db: Session, key: str, default: Any) -> Any:
    """Read a JSONB setting by key or return `default` when absent."""
    row = db.get(SystemSetting, key)
    return row.value if row is not None else default


def upsert_setting(db: Session, key: str, value: Any) -> SystemSetting:
    """Insert or update a singleton setting row and flush."""
    row = db.get(SystemSetting, key)
    if row is None:
        row = SystemSetting(key=key, value=value)
        db.add(row)
    else:
        row.value = value
    db.flush()
    return row


def read_runtime_settings(db: Session) -> dict[str, Any]:
    """Return effective HQ coordinates, web-side TX delay, and the fixed network ID."""
    cfg = get_settings()
    return {
        "hq_latitude": float(get_setting_value(db, "hq_latitude", cfg.hq_latitude)),
        "hq_longitude": float(get_setting_value(db, "hq_longitude", cfg.hq_longitude)),
        "tx_delay_ms": int(get_setting_value(db, "tx_delay_ms", cfg.rf_default_txdelay_ms)),
        "rf_network_source": SAFER247_NETWORK_SOURCE,
    }


def _encode_qr_string(data: dict[str, Any]) -> str:
    compact_json = json.dumps(data, separators=(",", ":"), ensure_ascii=True)
    return f"{QR_MAGIC_PREFIX}{compact_json}"


def build_onboarding_qr_payload(responder: Responder) -> dict[str, Any]:
    """Build the identity-only Personal Onboarding QR (`t: onboard`) for a responder.

    Incident types and radio timing are fixed in the mobile app, so the QR carries only
    the call sign, display name, and team type (PRD 5.1).
    """
    data = {
        "t": "onboard",
        "r": {
            "cs": responder.call_sign,
            "dn": responder.display_name,
            "tm": responder.team_type,
        },
    }
    return {"qr_text": _encode_qr_string(data), "data": data}
