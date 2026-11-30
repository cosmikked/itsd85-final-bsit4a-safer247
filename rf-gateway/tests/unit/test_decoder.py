"""Phase 1 (Increment 1.3) unit tests: Direwolf config, AX.25 unpack, atest parser, gateway."""

from __future__ import annotations

from pathlib import Path

import ax25
import pytest
from direwolf import DirewolfConfig, write_direwolf_config
from frames import (
    APRS_PID,
    parse_atest_output,
    unpack_ax25_frame,
)
from gateway import DirewolfGateway


def _make_sample_ax25(info: str, via: tuple[str, ...] = ()) -> bytes:
    """Build a valid AX.25 UI frame using `pyham_ax25` for unit tests."""
    dst = ax25.Address("APRS")
    dst.command_response = True
    src = ax25.Address("S247")
    via_addrs = [ax25.Address(v, repeater=True) for v in via] or None
    frame = ax25.Frame(
        dst=dst,
        src=src,
        via=via_addrs,
        control=ax25.Control(ax25.FrameType.UI),
        pid=APRS_PID,
        data=info.encode("latin-1"),
    )
    return frame.pack()


def test_write_direwolf_config_headless_udp_and_null_output(tmp_path: Path) -> None:
    cfg = DirewolfConfig(
        udp_audio_port=7355,
        kiss_port=8001,
        station_call="S247",
        runtime_dir=tmp_path,
    )
    conf_path = write_direwolf_config(cfg)
    text = conf_path.read_text(encoding="utf-8")

    assert "ACHANNELS 1" in text
    assert "ARATE 48000" in text
    assert "ADEVICE0 UDP:7355 null" in text
    assert "MODEM 1200" in text
    assert "KISSPORT 8001" in text
    assert "MYCALL S247" in text


def test_unpack_ax25_frame_valid_and_invalid() -> None:
    info = "/064215h0755.12N/12519.72E>[BCN|UNIT1]"
    raw = _make_sample_ax25(info, via=("WIDE1-1",))

    decoded = unpack_ax25_frame(raw)
    assert decoded is not None
    assert decoded.source_call == "S247"
    assert decoded.dest_call == "APRS"
    assert decoded.digipeaters == ("WIDE1-1",)
    assert decoded.raw_info == info
    assert decoded.tnc2 == f"S247>APRS,WIDE1-1:{info}"
    assert decoded.ax25_hex == raw.hex()

    # Garbage bytes must return None instead of raising.
    assert unpack_ax25_frame(b"\x00\x01\x02") is None


def test_parse_atest_output_strips_ansi_and_extracts_frames() -> None:
    ir_line = (
        "\x1b[0;32m[0.4] S247>APRS:"
        "/064215h0755.12N/12519.72E>[IR|UNIT2|FRE|RPT-4A9K2M]Fire\x1b[0m\n"
    )
    sample_stdout = (
        "Reading demo version...\n"
        "Audio file has 1 channel, 48000 samples/sec, 16 bits per sample.\n"
        f"{ir_line}"
        "[0.3] S247>APRS,WIDE1-1*::ALL      :[QM|UNIT1]Standing by\n"
        "2 packets decoded in 0.042 seconds.\n"
    )
    frames = parse_atest_output(sample_stdout)
    assert len(frames) == 2

    first, second = frames
    assert first.source_call == "S247"
    assert first.dest_call == "APRS"
    assert first.digipeaters == ()
    assert first.raw_info == "/064215h0755.12N/12519.72E>[IR|UNIT2|FRE|RPT-4A9K2M]Fire"
    assert first.ax25_hex != ""

    assert second.digipeaters == ("WIDE1-1",)
    assert second.raw_info == ":ALL      :[QM|UNIT1]Standing by"
    # Verify reconstructed AX.25 bytes round-trip cleanly through unpack_ax25_frame.
    repacked = unpack_ax25_frame(bytes.fromhex(second.ax25_hex))
    assert repacked is not None
    assert repacked.raw_info == second.raw_info


class _StubSupervisor:
    def __init__(self) -> None:
        self.is_running = False
        self.pid: int | None = None

    def start(self) -> None:
        self.is_running = True
        self.pid = 4321

    def stop(self) -> None:
        self.is_running = False
        self.pid = None


class _StubKiss:
    def __init__(self) -> None:
        self.status = "disconnected"

    def start(self) -> None:
        self.status = "connected"

    def stop(self) -> None:
        self.status = "disconnected"


def test_gateway_health_and_stream_frame_buffering(tmp_path: Path) -> None:
    cfg = DirewolfConfig(udp_audio_port=17355, runtime_dir=tmp_path)
    sup = _StubSupervisor()
    kiss = _StubKiss()
    gateway = DirewolfGateway(
        config=cfg,
        supervisor=sup,  # type: ignore[arg-type]
        kiss_client=kiss,
    )

    assert gateway.health()["status"] == "degraded"
    gateway.start()
    try:
        health = gateway.health()
        assert health["status"] == "ok"
        assert health["direwolf_running"] is True
        assert health["direwolf_pid"] == 4321
        assert health["kiss_status"] == "connected"

        # Simulate a KISS frame arriving from Direwolf and verify decode_pcm_stream drains it.
        sample_raw = _make_sample_ax25(":ALL      :[QM|UNIT1]Test packet")
        gateway._on_raw_ax25(sample_raw)

        frames = gateway.decode_pcm_stream(b"\x00" * 3840, wait_ms=0)
        assert len(frames) == 1
        assert frames[0].raw_info == ":ALL      :[QM|UNIT1]Test packet"

        # Odd-length PCM16 buffer must be rejected.
        with pytest.raises(ValueError, match="even"):
            gateway.decode_pcm_stream(b"\x00\x01\x02", wait_ms=0)
    finally:
        gateway.stop()

    assert gateway.health()["status"] == "degraded"
