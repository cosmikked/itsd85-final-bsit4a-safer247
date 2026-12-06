"""Shared outgoing APRS Quick Message encoding & rf-gateway TX bridge (T1, T3)."""

from __future__ import annotations

import base64
from dataclasses import dataclass
from datetime import UTC, datetime

import httpx
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.core.errors import ApiError
from app.db.models import Message, MessageTransmissionAttempt, User
from app.radio import SAFER247_NETWORK_SOURCE, AprsTx, GeoPoint, QuickMessagePayload
from app.radio.codecs.safer_tag import MAX_BODY_LENGTH, validate_ascii_line
from app.services.qr_catalog import read_runtime_settings


@dataclass(frozen=True)
class TxDispatchResult:
    """Result of encoding and attempting AFSK TX via `rf-gateway`."""

    message: Message
    attempt: MessageTransmissionAttempt
    audio_wav_base64: str | None
    rf_gateway_offline: bool


def validate_quick_message_body(raw_body: str) -> str:
    """Validate single-line printable ASCII <= 175 chars for `[QM]` broadcasts."""
    # Trim leading/trailing whitespace so blank/space-only messages are rejected cleanly.
    cleaned = raw_body.strip()
    if not cleaned:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "Message body cannot be blank.",
            details=[{"field": "body", "message": "Message body is required."}],
        )
    # Enforce the AX.25 payload budget (175 chars leaves room for APRS GPS + `[QM|S247]`).
    if len(cleaned) > MAX_BODY_LENGTH:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            f"Message exceeds {MAX_BODY_LENGTH} characters.",
            details=[{"field": "body", "message": f"Max {MAX_BODY_LENGTH} chars."}],
        )
    # Reject emojis, accented non-ASCII bytes, and newlines so APRS frames stay single-line ASCII.
    try:
        validate_ascii_line(cleaned, "Message")
    except ValueError as exc:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            str(exc),
            details=[{"field": "body", "message": str(exc)}],
        ) from exc
    return cleaned


def transmit_quick_message(
    db: Session,
    sender_user: User,
    body: str,
    lat: float | None = None,
    lng: float | None = None,
    use_gps: bool = True,
    existing_message: Message | None = None,
) -> TxDispatchResult:
    """Encode an outgoing `[QM]` APRS packet and modulate 48 kHz AFSK WAV via `rf-gateway`."""
    # Step 1: Validate body text and load runtime HQ/radio defaults from `system_settings`.
    clean_body = validate_quick_message_body(body)
    runtime = read_runtime_settings(db)
    settings = get_settings()
    now = datetime.now(UTC)

    # Step 2: Resolve GPS coordinates (custom Map Pin if supplied, otherwise HQ coords;
    # or `None` when `use_gps=False` to fall back to `:ALL      :` APRS addressing).
    geo_point: GeoPoint | None = None
    location_wkt: str | None = None
    if use_gps:
        eff_lat = float(lat if lat is not None else runtime["hq_latitude"])
        eff_lng = float(lng if lng is not None else runtime["hq_longitude"])
        geo_point = GeoPoint(latitude=eff_lat, longitude=eff_lng)
        location_wkt = f"SRID=4326;POINT({eff_lng:.6f} {eff_lat:.6f})"

    # Step 3: Encode Layer 4 `[QM|S247]...` -> Layer 3 APRS info -> Layer 2 AX.25 UI bytes.
    # Source is fixed to `S247` and symbol `/-` identifies the Command Center HQ station.
    tx = AprsTx(source=SAFER247_NETWORK_SOURCE, destination="APRS", symbol="/-")
    payload = QuickMessagePayload(sender=SAFER247_NETWORK_SOURCE, message=clean_body)
    try:
        encoded = tx.encode_packet(payload, location=geo_point, timestamp=now)
    except ValueError as exc:
        raise ApiError(422, "VALIDATION_ERROR", str(exc)) from exc

    # Step 4: Persist a new outgoing `messages` row (defaulting to `queued` in case rf-gateway
    # is down), or reuse the existing row when an operator clicks Resend / Retransmit.
    if existing_message is None:
        message = Message(
            direction="outgoing",
            sender_user_id=sender_user.id,
            body=clean_body,
            raw_tnc2=encoded.tnc2,
            decoded_payload={
                "kind": "quick_message",
                "sender": SAFER247_NETWORK_SOURCE,
                "message": clean_body,
            },
            location=location_wkt,
            transmission_status="queued",
        )
        db.add(message)
        db.flush()
    else:
        message = existing_message
        message.raw_tnc2 = encoded.tnc2
        if location_wkt is not None:
            message.location = location_wkt

    # Step 5: Compute sequential attempt number (`1, 2, 3...`) for audit history.
    last_attempt = int(
        db.scalar(
            select(func.coalesce(func.max(MessageTransmissionAttempt.attempt_number), 0)).where(
                MessageTransmissionAttempt.message_id == message.id
            )
        )
        or 0
    )
    attempt_num = last_attempt + 1

    audio_wav_base64: str | None = None
    rf_gateway_offline = False
    attempt_status = "queued"
    result_details: str | None = None

    # Step 6: Ask the internal `rf-gateway` container to modulate the AX.25 bytes into a
    # 48 kHz mono PCM16 Bell 202 AFSK WAV. If `rf-gateway` is offline (T3), do NOT crash:
    # keep the message safely `queued` so the operator can resend once the gateway returns.
    encode_url = f"{settings.rf_gateway_url.rstrip('/')}/encode-afsk"
    try:
        resp = httpx.post(
            encode_url,
            json={
                "ax25_hex": encoded.ax25_bytes.hex(),
                "txdelay_ms": int(runtime["tx_delay_ms"]),
                "txtail_ms": 50,
            },
            timeout=5.0,
        )
        if resp.status_code == 200 and resp.content[:4] == b"RIFF":
            audio_wav_base64 = base64.b64encode(resp.content).decode("ascii")
            attempt_status = "audio_complete"
            message.transmission_status = "audio_complete"
            message.sent_at = now
            result_details = f"Modulated {len(resp.content)} byte Bell 202 AFSK WAV."
        else:
            rf_gateway_offline = True
            message.transmission_status = "queued"
            result_details = (
                f"rf-gateway returned HTTP {resp.status_code}; message queued for resend."
            )
    except (httpx.HTTPError, OSError):
        rf_gateway_offline = True
        message.transmission_status = "queued"
        result_details = "rf-gateway unreachable; message queued for resend."

    # Step 7: Record this attempt row (`audio_complete` or `queued`) and flush; caller commits.
    attempt = MessageTransmissionAttempt(
        message_id=message.id,
        attempt_number=attempt_num,
        status=attempt_status,
        result_details=result_details,
        attempted_at=now,
    )
    db.add(attempt)
    db.flush()

    return TxDispatchResult(
        message=message,
        attempt=attempt,
        audio_wav_base64=audio_wav_base64,
        rf_gateway_offline=rf_gateway_offline,
    )
