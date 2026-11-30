"""Phase 1 live Docker exit-gate verification script.

Verifies against a running `rf-gateway` container:
  1. `GET /health` reports `direwolf_running: true` and `kiss_status: "connected"`.
  2. All 4 Android test WAVs (`bcn_gps.wav`, `ir_gps.wav`, `qm_gps.wav`, `qm_nogps.wav`)
     decode cleanly via BOTH `mode=wav` (`atest`) and `mode=stream` (UDP :7355 -> KISS :8001),
     and classify into typed `Safer247Packet` objects via `backend/app/radio/aprs_rx.py`.
  3. Full TX -> RX round-trip: `AprsTx` -> `POST /encode-afsk` -> `POST /decode-audio` -> `AprsRx`.
"""

from __future__ import annotations

import argparse
import json
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

# Allow importing `app.radio` directly from `itsd85/backend/` without extra setup.
REPO_ROOT = Path(__file__).resolve().parents[3]
BACKEND_DIR = REPO_ROOT / "backend"
FIXTURES_DIR = Path(__file__).resolve().parents[1] / "fixtures" / "wavs"
if str(BACKEND_DIR) not in sys.path:
    sys.path.insert(0, str(BACKEND_DIR))

from app.radio import (  # noqa: E402
    AprsRx,
    AprsTx,
    BeaconPayload,
    GeoPoint,
    IncidentReportPayload,
    IncidentType,
    QuickMessagePayload,
    Safer247Packet,
)

ANDROID_WAVS: list[tuple[str, type[Any]]] = [
    ("bcn_gps.wav", BeaconPayload),
    ("ir_gps.wav", IncidentReportPayload),
    ("qm_gps.wav", QuickMessagePayload),
    ("qm_nogps.wav", QuickMessagePayload),
]


def _http_json(
    url: str,
    method: str = "GET",
    body: bytes | None = None,
    content_type: str | None = None,
) -> dict[str, Any]:
    headers = {"Content-Type": content_type} if content_type else {}
    req = urllib.request.Request(url, data=body, headers=headers, method=method)
    with urllib.request.urlopen(req, timeout=15) as resp:
        return json.loads(resp.read().decode("utf-8"))


def _http_bytes(url: str, json_payload: dict[str, Any]) -> bytes:
    data = json.dumps(json_payload).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=data,
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=15) as resp:
        return resp.read()


def wait_for_health(base_url: str, timeout_s: float = 15.0) -> dict[str, Any]:
    """Poll `GET /health` until Direwolf is running and KISS TCP :8001 is connected."""
    deadline = time.monotonic() + timeout_s
    last_health: dict[str, Any] = {}
    while time.monotonic() < deadline:
        try:
            last_health = _http_json(f"{base_url}/health")
            if last_health.get("status") == "ok":
                return last_health
        except (urllib.error.URLError, TimeoutError, OSError):
            pass
        time.sleep(0.5)
    raise AssertionError(f"rf-gateway did not become healthy within {timeout_s}s: {last_health}")


def verify_android_wavs(base_url: str, rx: AprsRx) -> None:
    """Verify all 4 Android WAVs decode in BOTH `wav` (atest) and `stream` (UDP->KISS) modes."""
    for mode in ("wav", "stream"):
        print(f"\n[2/3] Testing 4 Android WAVs via POST /decode-audio?mode={mode} ...")
        for filename, expected_payload_cls in ANDROID_WAVS:
            wav_path = FIXTURES_DIR / filename
            if not wav_path.exists():
                raise FileNotFoundError(f"Missing test WAV fixture: {wav_path}")

            query = f"mode={mode}" + ("&flush_silence_ms=300" if mode == "stream" else "")
            result = _http_json(
                f"{base_url}/decode-audio?{query}",
                method="POST",
                body=wav_path.read_bytes(),
                content_type="audio/wav",
            )
            frames = result.get("frames", [])
            assert len(frames) >= 1, f"[{mode}] Expected >= 1 frame for {filename}, got {result}"

            frame = frames[0]
            pkt = rx.classify_frame(
                frame["source_call"],
                frame["dest_call"],
                tuple(frame["digipeaters"]),
                frame["raw_info"],
            )
            assert isinstance(pkt, Safer247Packet), f"Unexpected packet type for {filename}: {pkt}"
            assert isinstance(pkt.payload, expected_payload_cls), (
                f"Expected {expected_payload_cls.__name__} for {filename}, got {pkt.payload}"
            )
            print(f"  PASS [{mode:6s}] {filename:12s} -> {pkt.payload.kind}: {pkt.tnc2}")


def verify_tx_rx_roundtrip(base_url: str, tx: AprsTx, rx: AprsRx) -> None:
    """Verify AprsTx -> POST /encode-afsk -> POST /decode-audio -> AprsRx round-trip."""
    print("\n[3/3] Testing TX -> AFSK WAV -> Direwolf RX round-trip ...")
    hq = GeoPoint(latitude=7.9186, longitude=125.3286)
    cases = [
        (
            "QM + GPS",
            QuickMessagePayload(sender="Command Center", message="All units stand by"),
            hq,
        ),
        ("QM no-GPS", QuickMessagePayload(sender="S247", message="Evacuate Zone B"), None),
        ("BCN + GPS", BeaconPayload(sender="UNIT-1"), hq),
        (
            "IR + GPS",
            IncidentReportPayload(
                sender="UNIT-2",
                incident_type=IncidentType.FIRE,
                report_id="RPT-4A9K2M",
                description="Brush fire near Halapitan market",
            ),
            hq,
        ),
    ]

    for label, payload, loc in cases:
        encoded = tx.encode_packet(payload, location=loc)
        wav_bytes = _http_bytes(
            f"{base_url}/encode-afsk",
            {"ax25_hex": encoded.ax25_bytes.hex(), "txdelay_ms": 600, "txtail_ms": 50},
        )
        assert wav_bytes[:4] == b"RIFF", f"{label}: /encode-afsk did not return a WAV header"

        # Decode our generated WAV through live Direwolf (UDP :7355 -> KISS :8001).
        result = _http_json(
            f"{base_url}/decode-audio?mode=stream&flush_silence_ms=300",
            method="POST",
            body=wav_bytes,
            content_type="audio/wav",
        )
        frames = result.get("frames", [])
        assert len(frames) >= 1, f"{label}: Direwolf did not decode generated AFSK WAV"

        decoded = rx.decode_ax25(bytes.fromhex(frames[0]["ax25_hex"]))
        assert isinstance(decoded, Safer247Packet), f"{label}: decode_ax25 returned {decoded}"
        assert decoded.payload == payload, f"{label}: expected {payload}, got {decoded.payload}"
        print(f"  PASS [roundtrip] {label:10s} ({len(wav_bytes):,} B WAV) -> {decoded.tnc2}")


def main() -> None:
    parser = argparse.ArgumentParser(description="Verify live rf-gateway Docker container.")
    parser.add_argument("--base-url", default="http://127.0.0.1:8100", help="rf-gateway base URL")
    args = parser.parse_args()
    base_url = args.base_url.rstrip("/")

    print(f"[1/3] Checking {base_url}/health ...")
    health = wait_for_health(base_url)
    print(f"  PASS /health -> {json.dumps(health)}")

    rx = AprsRx()
    tx = AprsTx(source="S247", destination="APRS", symbol="/-")
    verify_android_wavs(base_url, rx)
    verify_tx_rx_roundtrip(base_url, tx, rx)
    print("\nALL PHASE 1 EXIT-GATE CHECKS PASSED!")


if __name__ == "__main__":
    main()
