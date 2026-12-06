"""RF Gateway bridge, Acoustic Audio Ingest & Live SSE Events (`/api/v1/rf/*`) (T2, T3)."""

from __future__ import annotations

import asyncio
from collections.abc import AsyncIterator
from typing import Annotated, Any, Literal

import httpx
from fastapi import APIRouter, Depends, Query, Request
from fastapi.responses import StreamingResponse
from pydantic import BaseModel
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.core.errors import ApiError
from app.core.security import require_auth
from app.db.models import User
from app.db.session import get_db
from app.services.rf_events import rf_event_broker
from app.services.rf_rx import ingest_ax25_frames

router = APIRouter(prefix="/api/v1/rf", tags=["RF Gateway"])


class RfGatewayStatusOut(BaseModel):
    """Live health status of the internal `rf-gateway` Direwolf container."""

    status: str
    direwolf_running: bool
    kiss_status: str
    rf_gateway_url: str


class RfAudioIngestOut(BaseModel):
    """Summary returned after forwarding audio to `rf-gateway` and persisting packets."""

    mode: str
    decoded_frames: int
    ignored_non_s247: int
    deduped_echoes: int
    created_messages: int
    created_beacons: int
    created_incidents: int
    deduped_incidents: int
    auto_notes: int
    events: list[dict[str, Any]]


@router.get("/status", response_model=RfGatewayStatusOut)
def get_rf_gateway_status(
    _user: Annotated[User, Depends(require_auth)],
) -> RfGatewayStatusOut:
    """Check `rf-gateway` Direwolf + KISS readiness with safe offline fallback (T3)."""
    settings = get_settings()
    base_url = settings.rf_gateway_url.rstrip("/")
    try:
        resp = httpx.get(f"{base_url}/health", timeout=2.0)
        if resp.status_code == 200:
            body = resp.json()
            return RfGatewayStatusOut(
                status=str(body.get("status", "degraded")),
                direwolf_running=bool(body.get("direwolf_running", False)),
                kiss_status=str(body.get("kiss_status", "unknown")),
                rf_gateway_url=base_url,
            )
    except (httpx.HTTPError, OSError, ValueError):
        pass

    return RfGatewayStatusOut(
        status="offline",
        direwolf_running=False,
        kiss_status="disconnected",
        rf_gateway_url=base_url,
    )


async def _extract_audio_bytes(request: Request) -> bytes:
    """Read raw 48 kHz PCM/WAV bytes from binary request body or multipart upload."""
    content_type = (request.headers.get("content-type") or "").lower()
    if content_type.startswith("multipart/form-data"):
        form = await request.form()
        upload = form.get("file") or form.get("audio")
        if upload is None or not hasattr(upload, "read"):
            raise ApiError(
                422,
                "VALIDATION_ERROR",
                "Multipart audio upload must include a 'file' or 'audio' field.",
            )
        return await upload.read()
    return await request.body()


@router.post("/audio-ingest", response_model=RfAudioIngestOut)
async def ingest_audio(
    request: Request,
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
    mode: Annotated[Literal["auto", "stream", "wav"], Query()] = "auto",
    flush_silence_ms: Annotated[int, Query(ge=0, le=2000)] = 0,
) -> RfAudioIngestOut:
    """Forward 48 kHz PCM/WAV audio to `rf-gateway`, decode APRS frames, and persist."""
    raw_bytes = await _extract_audio_bytes(request)
    if not raw_bytes:
        raise ApiError(422, "VALIDATION_ERROR", "Audio payload must not be empty.")

    settings = get_settings()
    decode_url = f"{settings.rf_gateway_url.rstrip('/')}/decode-audio"
    forward_type = "audio/wav" if raw_bytes[:4] == b"RIFF" else "application/octet-stream"

    # Forward raw PCM/WAV to internal `rf-gateway` (`T2`: zero browser-side DSP).
    try:
        resp = httpx.post(
            decode_url,
            params={"mode": mode, "flush_silence_ms": flush_silence_ms},
            content=raw_bytes,
            headers={"Content-Type": forward_type},
            timeout=10.0,
        )
    except (httpx.HTTPError, OSError) as exc:
        raise ApiError(
            503,
            "RF_GATEWAY_OFFLINE",
            "RF Gateway is offline or unreachable.",
        ) from exc

    if resp.status_code == 503:
        raise ApiError(503, "RF_GATEWAY_OFFLINE", "RF Gateway Direwolf service is unavailable.")
    if resp.status_code == 400:
        detail = (
            resp.json().get("detail", "Invalid audio format.")
            if resp.content
            else "Bad audio."
        )
        raise ApiError(422, "VALIDATION_ERROR", str(detail))
    if resp.status_code != 200:
        raise ApiError(503, "RF_GATEWAY_OFFLINE", f"RF Gateway error (HTTP {resp.status_code}).")

    body = resp.json()
    frames = body.get("frames", [])
    summary = ingest_ax25_frames(db, frames)

    return RfAudioIngestOut(
        mode=str(body.get("mode", mode)),
        decoded_frames=summary.decoded_frames,
        ignored_non_s247=summary.ignored_non_s247,
        deduped_echoes=summary.deduped_echoes,
        created_messages=summary.created_messages,
        created_beacons=summary.created_beacons,
        created_incidents=summary.created_incidents,
        deduped_incidents=summary.deduped_incidents,
        auto_notes=summary.auto_notes,
        events=summary.events,
    )


@router.get("/events")
async def stream_rf_events(
    request: Request,
    _user: Annotated[User, Depends(require_auth)],
    once: Annotated[bool, Query(description="Emit initial frame and close (test helper)")] = False,
) -> StreamingResponse:
    """Stream live decoded RF beacons, messages, and incidents via Server-Sent Events."""

    async def _event_generator() -> AsyncIterator[str]:
        async with rf_event_broker.subscribe() as queue:
            yield ": connected\n\n"
            if once:
                return
            while True:
                if await request.is_disconnected():
                    break
                try:
                    frame = await asyncio.wait_for(queue.get(), timeout=15.0)
                    yield frame
                except TimeoutError:
                    # Periodic SSE comment keeps reverse proxies (Caddy/Cloudflare) alive.
                    yield ": keepalive\n\n"

    return StreamingResponse(
        _event_generator(),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no",
        },
    )
