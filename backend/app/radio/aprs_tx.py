from __future__ import annotations

from datetime import datetime

import ax25

from .codecs.message import FALLBACK_ADDRESSEE, format_addressed_message
from .codecs.position import format_position
from .codecs.safer_tag import encode_tag, validate_ascii_line
from .codecs.tnc2 import format_tnc2
from .protocol import (
    APRS_PID,
    BeaconPayload,
    EncodedTxPacket,
    GeoPoint,
    SaferPayload,
)

MAX_INFO_BYTES = 256


class AprsTx:
    """SAFER 247 TX orchestrator: typed SaferPayload -> APRS L3 info -> raw AX.25 UI bytes."""

    def __init__(
        self,
        source: str = "S247",
        destination: str = "APRS",
        digipeaters: tuple[str, ...] = (),
        symbol: str = "/-",
    ) -> None:
        # Normalize AX.25 call signs to uppercase (AX.25 addresses are always uppercase ASCII).
        self.source = source.strip().upper()
        self.destination = destination.strip().upper()
        self.digipeaters = tuple(d.strip().upper() for d in digipeaters if d.strip())

        # Fall back to HQ symbol `/-` if a caller passes an invalid symbol string.
        self.symbol = symbol if len(symbol) == 2 else "/-"

    def encode_tag(self, payload: SaferPayload) -> str:
        """Encode a SAFER 247 payload into `<SAFER247_TAG><BODY>`."""
        return encode_tag(payload)

    def encode_info_field(
        self,
        payload: SaferPayload,
        location: GeoPoint | None = None,
        timestamp: datetime | None = None,
    ) -> str:
        """Build the APRS Layer 3 info field (position report or `:ALL      :` fallback)."""

        # Step 1 (Layer 4): format `[BCN|...]`, `[QM|...]`, or `[IR|...]` tag + body.
        tagged = encode_tag(payload)

        if location is not None:
            # Primary path: standard APRS timestamped position report + SAFER 247 tag.
            info = format_position(
                latitude=location.latitude,
                longitude=location.longitude,
                symbol=self.symbol,
                comment=tagged,
                timestamp=timestamp,
            )
        else:
            # No-GPS fallback (`:ALL      :`) is allowed for QM/IR, never for GPS beacons.
            if isinstance(payload, BeaconPayload):
                raise ValueError("Location Beacon requires a valid GPS GeoPoint.")
            info = format_addressed_message(FALLBACK_ADDRESSEE, tagged)

        # AX.25 standard limits the information field of a single UI frame to 256 bytes.
        if len(info.encode("latin-1")) > MAX_INFO_BYTES:
            raise ValueError(
                f"APRS info field exceeds {MAX_INFO_BYTES} bytes (actual: {len(info)})."
            )
        return info

    def _build_ax25(self, info_field: str) -> EncodedTxPacket:
        dst_addr = ax25.Address(self.destination)

        # AX.25 UI command frames set the C/R bit on destination (SSID byte = 0xE0).
        # pyham_ax25 defaults this to False, so we set it explicitly to match Ax25Frame.kt.
        dst_addr.command_response = True
        src_addr = ax25.Address(self.source)
        # Digipeater hops (e.g., WIDE1-1) must be marked repeater=True in pyham_ax25.
        via_addrs = [ax25.Address(v, repeater=True) for v in self.digipeaters] or None

        frame = ax25.Frame(
            dst=dst_addr,
            src=src_addr,
            via=via_addrs,
            control=ax25.Control(ax25.FrameType.UI),  # 0x03 Unnumbered Information frame
            pid=APRS_PID,  # 0xF0 No Layer 3 (required by APRS)
            data=info_field.encode("latin-1"),  # 1-to-1 single-byte ASCII wire encoding
        )
        
        tnc2 = format_tnc2(self.source, self.destination, self.digipeaters, info_field)
        return EncodedTxPacket(info_field=info_field, tnc2=tnc2, ax25_bytes=frame.pack())

    def encode_packet(
        self,
        payload: SaferPayload,
        location: GeoPoint | None = None,
        timestamp: datetime | None = None,
    ) -> EncodedTxPacket:
        """Encode a SAFER 247 payload into info field, TNC2 line, and raw AX.25 bytes."""
        # Build Layer 3+4 text first, then wrap it in the Layer 2 AX.25 binary frame.
        info_field = self.encode_info_field(payload, location=location, timestamp=timestamp)
        return self._build_ax25(info_field)

    def encode_plain_message(
        self,
        message: str,
        addressee: str = FALLBACK_ADDRESSEE,
    ) -> EncodedTxPacket:
        """Build a plain APRS `:ALL      :text` packet without SAFER 247 tags."""
        # Useful for raw RF smoke tests without SAFER 247 `[TAG|...]` framing.
        if not message.strip():
            raise ValueError("Message must not be blank.")
        validate_ascii_line(message, "Message")
        info_field = format_addressed_message(addressee, message)
        if len(info_field.encode("latin-1")) > MAX_INFO_BYTES:
            raise ValueError(f"APRS info field exceeds {MAX_INFO_BYTES} bytes.")
        return self._build_ax25(info_field)
