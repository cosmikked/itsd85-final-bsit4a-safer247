"""System settings accessors and offline S247:1 QR payload builders."""

from __future__ import annotations

import json
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.db.models import Barangay, IncidentType, Responder, SystemSetting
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


def bump_catalog_version(db: Session) -> int:
    """Atomically increment `catalog_version` in `system_settings` and return new value."""
    current = get_setting_value(db, "catalog_version", 1)
    next_version = int(current) + 1
    upsert_setting(db, "catalog_version", next_version)
    return next_version


def read_runtime_settings(db: Session) -> dict[str, Any]:
    """Return effective HQ, radio timing, catalog version, and fixed network ID."""
    cfg = get_settings()
    return {
        "hq_latitude": float(get_setting_value(db, "hq_latitude", cfg.hq_latitude)),
        "hq_longitude": float(get_setting_value(db, "hq_longitude", cfg.hq_longitude)),
        "tx_delay_ms": int(get_setting_value(db, "tx_delay_ms", cfg.rf_default_txdelay_ms)),
        "beacon_interval_sec": int(
            get_setting_value(db, "beacon_interval_sec", cfg.rf_default_beacon_interval_sec)
        ),
        "catalog_version": int(get_setting_value(db, "catalog_version", 1)),
        "rf_network_source": SAFER247_NETWORK_SOURCE,
    }


def _build_qr_incident_types(db: Session) -> list[dict[str, Any]]:
    rows = db.scalars(
        select(IncidentType).order_by(IncidentType.is_system.desc(), IncidentType.id.asc())
    ).all()
    return [
        {
            "n": item.name,
            "col": item.color_hex,
            "a": 1 if item.is_active else 0,
        }
        for item in rows
    ]


def _build_rf_block(runtime: dict[str, Any]) -> dict[str, Any]:
    return {
        "st": SAFER247_NETWORK_SOURCE,
        "tx": runtime["tx_delay_ms"],
        "bi": runtime["beacon_interval_sec"],
    }


def _encode_qr_string(data: dict[str, Any]) -> str:
    compact_json = json.dumps(data, separators=(",", ":"), ensure_ascii=True)
    return f"{QR_MAGIC_PREFIX}{compact_json}"


def build_catalog_qr_payload(db: Session) -> dict[str, Any]:
    """Build the Shared Catalog Sync QR (`t: catalog`) payload and formatted string."""
    runtime = read_runtime_settings(db)
    data = {
        "t": "catalog",
        "v": runtime["catalog_version"],
        "rf": _build_rf_block(runtime),
        "it": _build_qr_incident_types(db),
    }
    return {
        "qr_text": _encode_qr_string(data),
        "catalog_version": runtime["catalog_version"],
        "data": data,
    }


def build_onboarding_qr_payload(db: Session, responder: Responder) -> dict[str, Any]:
    """Build the Personal Onboarding QR (`t: onboard`) payload for a specific responder."""
    runtime = read_runtime_settings(db)
    barangay_name: str | None = None
    if responder.assigned_barangay_id is not None:
        bg = db.get(Barangay, responder.assigned_barangay_id)
        barangay_name = bg.name if bg is not None else None

    data = {
        "t": "onboard",
        "v": runtime["catalog_version"],
        "r": {
            "cs": responder.call_sign,
            "dn": responder.display_name,
            "tm": responder.team_type,
            "bg": barangay_name,
        },
        "rf": _build_rf_block(runtime),
        "it": _build_qr_incident_types(db),
    }
    return {
        "qr_text": _encode_qr_string(data),
        "catalog_version": runtime["catalog_version"],
        "data": data,
    }
