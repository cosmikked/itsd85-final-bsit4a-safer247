from __future__ import annotations

from typing import Any

from afsk import (
    DEFAULT_TXDELAY_MS,
    DEFAULT_TXTAIL_MS,
    SAMPLE_RATE_HZ,
    encode_ax25_to_wav,
    wav_to_pcm16,
)
from fastapi import APIRouter, HTTPException, Query, Request, Response
from gateway import DirewolfGateway
from pydantic import BaseModel, Field
from starlette.concurrency import run_in_threadpool

router = APIRouter()

class EncodeAfskRequest(BaseModel):
    """JSON body for `POST /encode-afsk`"""

    # bec JSON cannot hold raw binary bytes
    ax25_hex: str = Field(..., min_length=2, description="Raw AX.25 UI frame bytes as hex") 
    txdelay_ms: int = Field(default=DEFAULT_TXDELAY_MS, ge=0, le=3000)
    txtail_ms: int = Field(default=DEFAULT_TXTAIL_MS, ge=0, le=1000)

@router.get("/health")
def get_health(request: Request) -> dict[str, Any]:
    """Report live Direwolf process and KISS TCP :8001 connection status."""
    gateway: DirewolfGateway = request.app.state.gateway
    return gateway.health() 

@router.post("/encode-afsk")
def encode_afsk(payload: EncodeAfskRequest) -> Response:
    """Modulate raw AX.25 UI bytes into a 48 kHz mono PCM16 Bell 202 AFSK WAV.

    Expected request (from `backend/` over internal Docker HTTP):
      - Content-Type: `application/json`
      - Body: `{"ax25_hex": "<hex bytes>", "txdelay_ms": 600, "txtail_ms": 50}`

    Returns:
      - `200 OK` with `Content-Type: audio/wav` (playable 48 kHz mono PCM16 WAV)
        which `backend/` returns to Chrome for speaker playback.
    """

    try: 
        raw_ax25 = bytes.fromhex(payload.ax25_hex.strip())
    except ValueError as exc: 
        raise HTTPException(status_code=400, detail="ax25_hex must be valid hex bytes.") from exc


    try: 
        wav_bytes = encode_ax25_to_wav(
            ax25_without_fcs=raw_ax25,
            sample_rate=SAMPLE_RATE_HZ,
            txdelay_ms=payload.txdelay_ms,
            txtail_ms=payload.txtail_ms
        )
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc

    # sent to backend/ then sent to browser where the .wav file is played in computer speakers
    return Response(content=wav_bytes, media_type="audio/wav")

async def _extract_audio_bytes(request: Request) -> bytes: 
    """Read raw audio bytes from either a direct binary body or multipart file upload.""" 
    content_type = (request.headers.get("content-type") or "").lower()
    if content_type.startswith("multipart/form-data"):
        form = await request.form() 
        upload = form.get("file") or form.get("audio")
        if upload is None or not hasattr(upload, "read"):
            raise HTTPException(status_code=400, detail="Multipart upload must include 'file'.")
        return await upload.read() 
    return await request.body() 

@router.post("/decode-audio")
async def decode_audio(
    request: Request,
    mode: str = Query(default="auto", pattern="^(auto|stream|wav)$"),
    flush_silence_ms: int = Query(default=0, ge=0, le=2000),
) -> dict[str, Any]:
    """Decode incoming 48 kHz mono PCM16 or WAV audio into Layer 2 AX.25 frames.

    Expected request (forwarded by `backend/` from Chrome mic or WAV uploader):
      - Live mic stream: `Content-Type: application/octet-stream` (raw 48 kHz PCM16)
      - Direct WAV bytes: `Content-Type: audio/wav` (48 kHz mono 16-bit WAV)
      - Multipart upload: `Content-Type: multipart/form-data` with field `file` or `audio`
      - Optional query params: `?mode=auto|stream|wav&flush_silence_ms=0..2000`

    Returns:
      - `200 OK` JSON: `{"mode": "stream" | "wav", "frames": [DecodedFrame, ...]}`
        for `backend/` to classify via `AprsRx` and persist to PostGIS.
    """

    gateway: DirewolfGateway = request.app.state.gateway
    raw_bytes = await _extract_audio_bytes(request)

    if not raw_bytes:
        raise HTTPException(status_code=400, detail="Audio payload must not be empty.")


    # Every standard WAV file begins with the 4-byte ASCII signature "RIFF".
    is_wav = raw_bytes[:4] == b"RIFF"
    resolved_mode = ("wav" if is_wav else "stream") if mode == "auto" else mode

    try: 
        if resolved_mode == "wav":
            if not is_wav:
                raise HTTPException(status_code=400, detail="mode=wav requires a valid WAV file.")
            frames = await run_in_threadpool(gateway.decode_wav_atest, raw_bytes)

        else:
            pcm_bytes = raw_bytes
            effective_flush = flush_silence_ms
            if is_wav:
                pcm_bytes, sample_rate = wav_to_pcm16(raw_bytes)
                if sample_rate != SAMPLE_RATE_HZ:
                    raise HTTPException(
                        status_code=400,
                        detail=f"Expected {SAMPLE_RATE_HZ} Hz WAV, got {sample_rate} Hz."
                    )
                effective_flush = flush_silence_ms or 250 
            frames = await run_in_threadpool(
                gateway.decode_pcm_stream,
                pcm_bytes,
                flush_silence_ms=effective_flush)
    except ValueError as exc: 
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except RuntimeError as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc 

    return {
        "mode": resolved_mode,
        "frames": [frame.to_dict() for frame in frames]
    }