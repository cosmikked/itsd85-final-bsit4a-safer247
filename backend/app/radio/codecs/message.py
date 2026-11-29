from __future__ import annotations

from dataclasses import dataclass


@dataclass(frozen=True)
class ParsedAddressedMessage:
    """Decoded components of an APRS addressed text message.

    Attributes:
        addressee: Trimmed destination callsign or group (e.g., "ALL").
        text: Message body following the second colon (e.g., SAFER 247 tag and body).
    """

    addressee: str
    text: str


def parse_addressed_message(info_field: str) -> ParsedAddressedMessage | None:
    """Parse an APRS addressed message in `:ADDRESSEE:text` format."""
    cleaned = info_field.lstrip().rstrip("\x00\r\n")
    # Keep printable ASCII only (0x20..0x7E)
    ascii_chars = []
    for ch in cleaned:
        if 32 <= ord(ch) <= 126:
            ascii_chars.append(ch)
        else:
            break
    cleaned = "".join(ascii_chars)

    if not cleaned.startswith(":"):
        return None

    rest = cleaned[1:]
    colon_idx = rest.find(":")

    if colon_idx < 1 or colon_idx > 9:
        return None

    addressee = rest[:colon_idx].strip()

    if not addressee:
        return None

    return ParsedAddressedMessage(addressee=addressee, text=rest[colon_idx + 1 :])


FALLBACK_ADDRESSEE = "ALL"


def format_addressed_message(addressee: str, text: str) -> str:
    """Format an APRS addressed message (`:ADDRESSEE:text`, 9-char space-padded)."""
    # APRS spec requires the addressee field between colons to be exactly 9 chars
    # (right-padded with spaces), e.g. `:ALL      :[QM|S247]Hello`.
    padded = f"{addressee.strip().upper():<9}"[:9]
    return f":{padded}:{text}"
