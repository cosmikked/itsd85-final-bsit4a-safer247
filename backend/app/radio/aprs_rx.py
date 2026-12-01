from __future__ import annotations

import ax25

from .codecs.message import parse_addressed_message
from .codecs.position import parse_position
from .codecs.safer_tag import decode_tag
from .codecs.tnc2 import format_tnc2
from .protocol import (
    APRS_PID,
    SAFER247_NETWORK_SOURCE,
    AprsPacket,
    BeaconPayload,
    GeoPoint,
    OtherPacket,
    PositionPacket,
    Safer247Packet,
    TextMessagePacket,
)


class AprsRx:
    """SAFER 247 RX orchestrator: raw AX.25 bytes -> typed AprsPacket."""

    def __init__(
        self,
        accepted_destinations: set[str] | None = None,
        accepted_sources: set[str] | None = None,
    ) -> None:
        self.accepted_destinations = accepted_destinations or {"APRS"}
        # Fixed SAFER 247 AX.25 network source filter: ignores unrelated amateur radio APRS frames.
        self.accepted_sources = accepted_sources or {SAFER247_NETWORK_SOURCE}

    def decode_ax25(self, raw_ax25: bytes | bytearray) -> AprsPacket | None:
        """Unpack a raw AX.25 UI frame and classify its APRS payload."""
        try:
            frame = ax25.Frame.unpack(raw_ax25)
        except Exception:
            return None

        # APRS requires AX.25 UI frame (0x03) with PID 0xF0
        if frame.control.frame_type is not ax25.FrameType.UI or frame.pid != APRS_PID:
            return None

        source = str(frame.src)
        destination = str(frame.dst)
        digipeaters = tuple(str(v) for v in (frame.via or ()))
        info = (frame.data or b"").decode("latin-1").rstrip("\x00\r\n")
        return self.classify_frame(source, destination, digipeaters, info)

    def classify_frame(
        self,
        source: str,
        destination: str,
        digipeaters: tuple[str, ...],
        info: str,
    ) -> AprsPacket | None:
        """Route decoded AX.25 header + info through L3/L4 codecs into an AprsPacket."""
        if not info:
            return None

        source_base = source.upper().strip().split("-")[0]
        if source_base not in self.accepted_sources:
            return None

        dest_base = destination.upper().strip().split("-")[0]
        is_accepted_dest = dest_base in self.accepted_destinations
        tnc2 = format_tnc2(source, destination, digipeaters, info)

        # 1. Primary path: APRS Position Report
        pos = parse_position(info)
        if pos is not None:
            if is_accepted_dest:
                payload = decode_tag(pos.comment)
                if payload is not None:
                    return Safer247Packet(
                        source_call=source,
                        dest_call=destination,
                        raw_info=info,
                        digipeaters=digipeaters,
                        tnc2=tnc2,
                        payload=payload,
                        location=GeoPoint(pos.latitude, pos.longitude),
                        timestamp=pos.timestamp,
                        symbol=pos.symbol,
                    )
            return PositionPacket(
                source_call=source,
                dest_call=destination,
                raw_info=info,
                latitude=pos.latitude,
                longitude=pos.longitude,
                symbol=pos.symbol,
                comment=pos.comment,
                timestamp=pos.timestamp,
                tnc2=tnc2,
            )

        # 2. No-GPS fallback path: APRS Addressed Message (`:ALL      :...`)
        msg = parse_addressed_message(info)
        if msg is not None:
            if is_accepted_dest:
                payload = decode_tag(msg.text)
                # Beacons require valid GPS coordinates — reject over :ALL fallback
                if payload is not None and not isinstance(payload, BeaconPayload):
                    return Safer247Packet(
                        source_call=source,
                        dest_call=destination,
                        raw_info=info,
                        digipeaters=digipeaters,
                        tnc2=tnc2,
                        payload=payload,
                        location=None,
                        timestamp=None,
                        symbol=None,
                    )
            return TextMessagePacket(
                source_call=source,
                dest_call=destination,
                raw_info=info,
                addressee=msg.addressee,
                message_text=msg.text,
                tnc2=tnc2,
            )

        # 3. Any other valid AX.25 UI packet
        return OtherPacket(
            source_call=source,
            dest_call=destination,
            raw_info=info,
            tnc2=tnc2,
        )
