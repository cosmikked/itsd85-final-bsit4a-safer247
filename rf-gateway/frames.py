"""Pure, stateless Layer 2 AX.25 / TNC2 / `atest` frame parsers for `rf-gateway`.

Converts between raw AX.25 UI frame bytes (from KISS TCP `:8001`), Direwolf `atest`
text output, and JSON-serializable `DecodedFrame` objects.
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from typing import Any

import ax25

APRS_PID = 0xF0  # AX.25 Protocol ID for APRS UI frames
_ANSI_RE = re.compile(r"\x1b\[[0-9;]*m")
# Matches Direwolf `atest` decoded lines, e.g. `[0.4] S247>APRS:/064215h...`
_ATEST_LINE_RE = re.compile(r"^\[[^\]]+\]\s+([A-Z0-9-]+)>([^:]+):(.*)$")


@dataclass(frozen=True)
class DecodedFrame:
    """Layer 2 AX.25 / TNC2 frame returned by `rf-gateway` to the backend API."""

    source_call: str
    dest_call: str
    digipeaters: tuple[str, ...]
    raw_info: str
    tnc2: str
    ax25_hex: str

    def to_dict(self) -> dict[str, Any]:
        """Serialize into a JSON-friendly dictionary for HTTP responses."""
        return {
            "source_call": self.source_call,
            "dest_call": self.dest_call,
            "digipeaters": list(self.digipeaters),
            "raw_info": self.raw_info,
            "tnc2": self.tnc2,
            "ax25_hex": self.ax25_hex,
        }


def format_tnc2(
    source: str,
    destination: str,
    digipeaters: tuple[str, ...],
    info: str,
) -> str:
    """Format AX.25 address header and info payload into a TNC2 string."""
    via = "".join(f",{hop}" for hop in digipeaters)
    return f"{source}>{destination}{via}:{info}"


def pack_ax25_ui(
    source: str,
    destination: str,
    digipeaters: tuple[str, ...],
    info: str,
) -> bytes:
    """Pack a TNC2 header + info string into raw AX.25 UI bytes."""
    # Match Android Ax25Frame.kt: destination carries Command/Response bit (0xE0).
    dst_addr = ax25.Address(destination)
    dst_addr.command_response = True
    src_addr = ax25.Address(source)
    via_addrs = [ax25.Address(v.rstrip("*"), repeater=True) for v in digipeaters if v] or None

    frame = ax25.Frame(
        dst=dst_addr,
        src=src_addr,
        via=via_addrs,
        control=ax25.Control(ax25.FrameType.UI),
        pid=APRS_PID,
        data=info.encode("latin-1"),
    )
    return frame.pack()


def unpack_ax25_frame(raw_ax25: bytes | bytearray) -> DecodedFrame | None:
    """Unpack raw AX.25 bytes received over KISS into a `DecodedFrame`."""
    try:
        frame = ax25.Frame.unpack(raw_ax25)
    except Exception:
        return None

    # Only accept APRS AX.25 UI frames (Control = 0x03, PID = 0xF0).
    if frame.control.frame_type is not ax25.FrameType.UI or frame.pid != APRS_PID:
        return None

    source = str(frame.src)
    destination = str(frame.dst)
    digipeaters = tuple(str(v) for v in (frame.via or ()))
    raw_info = (frame.data or b"").decode("latin-1").rstrip("\x00\r\n")
    if not raw_info:
        return None

    return DecodedFrame(
        source_call=source,
        dest_call=destination,
        digipeaters=digipeaters,
        raw_info=raw_info,
        tnc2=format_tnc2(source, destination, digipeaters, raw_info),
        ax25_hex=bytes(raw_ax25).hex(),
    )


def parse_atest_output(stdout_text: str) -> list[DecodedFrame]:
    """Extract all decoded APRS frames from Direwolf `atest` stdout text."""
    frames: list[DecodedFrame] = []
    for raw_line in stdout_text.splitlines():
        # Strip any ANSI color sequences and trailing whitespace before matching.
        line = _ANSI_RE.sub("", raw_line).rstrip("\r\n")
        match = _ATEST_LINE_RE.match(line)
        if not match:
            continue

        source = match.group(1).strip().upper()
        dest_and_via = [part.strip().upper() for part in match.group(2).split(",") if part.strip()]
        if not dest_and_via:
            continue

        destination = dest_and_via[0]
        # Remove `*` digipeated markers when packing clean AX.25 call signs.
        digipeaters = tuple(hop.rstrip("*") for hop in dest_and_via[1:])
        raw_info = match.group(3)
        if not raw_info:
            continue

        tnc2 = format_tnc2(source, destination, digipeaters, raw_info)
        try:
            ax25_hex = pack_ax25_ui(source, destination, digipeaters, raw_info).hex()
        except Exception:
            # Keep the decoded TNC2 frame even if a non-standard call sign cannot pack.
            ax25_hex = ""

        frames.append(
            DecodedFrame(
                source_call=source,
                dest_call=destination,
                digipeaters=digipeaters,
                raw_info=raw_info,
                tnc2=tnc2,
                ax25_hex=ax25_hex,
            )
        )
    return frames
