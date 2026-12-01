from __future__ import annotations

import secrets

from ..protocol import (
    MAX_INCIDENT_TYPE_LENGTH,
    BeaconPayload,
    IncidentReportPayload,
    QuickMessagePayload,
    SaferPayload,
    normalize_incident_type_name,
)

MAX_BODY_LENGTH = 175  # Quick Message `[QM]` body budget
MAX_INCIDENT_DESCRIPTION_LENGTH = 155  # `[IR]` body budget (fits 24-char type inside 256 B AX.25)
MAX_SENDER_LENGTH = 24
MAX_REPORT_ID_LENGTH = 12

# Header delimiters and line breaks would corrupt `[TAG|SENDER|...]` parsing on RX.
_FORBIDDEN_HEADER_CHARS = set("|[]\r\n")
_REPORT_ID_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"


def decode_tag(tagged_text: str) -> SaferPayload | None:
    """Parse a SAFER 247 `<SAFER247_TAG><BODY>` string into a typed payload.

    Supports the three MVP Layer 4 tags (`BCN`, `QM`, and `IR`) with
    case-insensitive tag and incident-type matching. SSTV tags (`IMG`,
    `IMGEND`) are intentionally excluded in ITSD 85; an optional trailing
    `|IMG` token on `[IR]` is defensively accepted and ignored so incident
    text from unmodified field phones is never dropped.
    """
    trimmed = tagged_text.lstrip()

    if not trimmed.startswith("["):
        return None

    close_idx = trimmed.find("]")

    if close_idx <= 1:
        return None

    header = trimmed[1:close_idx]
    body = trimmed[close_idx + 1 :]
    parts = header.split("|")

    if len(parts) < 2:
        return None

    tag = parts[0].upper()
    sender = parts[1].strip()

    if not sender:
        return None

    if tag == "BCN":
        return BeaconPayload(sender=sender) if len(parts) == 2 else None

    if tag == "QM":
        return QuickMessagePayload(sender=sender, message=body) if len(parts) == 2 else None

    if tag == "IR":
        if len(parts) not in (4, 5):
            return None

        # Accept any valid 1..24 char printable ASCII type name (plus legacy FRE/FLD/VEH/MED/LND
        # aliases) so dynamic or field "Other" incident types are never dropped over RF.
        inc_type = normalize_incident_type_name(parts[2])
        report_id = parts[3].strip()

        if inc_type is None or not report_id:
            return None

        if len(parts) == 5 and parts[4].strip().upper() != "IMG":
            return None

        return IncidentReportPayload(
            sender=sender,
            incident_type=inc_type,
            report_id=report_id,
            description=body,
        )

    return None


def generate_report_id() -> str:
    """Generate a compact 10-char report ID like `RPT-4A9K2M`."""
    # Use cryptographically random uppercase alphanumeric chars to avoid collisions across devices.
    suffix = "".join(secrets.choice(_REPORT_ID_ALPHABET) for _ in range(6))
    return f"RPT-{suffix}"


def validate_ascii_line(value: str, field_name: str) -> None:
    """Ensure a string contains only single-line printable ASCII (`0x20..0x7E`)."""
    # 0x20 (' ') through 0x7E ('~') rejects control chars, newlines, and non-ASCII/emoji bytes.
    if any(not (0x20 <= ord(ch) <= 0x7E) for ch in value):
        raise ValueError(f"{field_name} must be single-line printable ASCII (0x20..0x7E).")


def _validate_header_token(value: str, max_len: int, field_name: str) -> None:
    # Reject empty/whitespace-only or oversized header fields (sender / report_id).
    if not value.strip() or len(value) > max_len:
        raise ValueError(f"{field_name} must be 1..{max_len} characters.")
    validate_ascii_line(value, field_name)
    # Block bracket/pipe delimiters so `[TAG|SENDER|...]` never splits unexpectedly on decode.
    if any(ch in _FORBIDDEN_HEADER_CHARS for ch in value):
        raise ValueError(f"{field_name} cannot contain |, [, ], CR, or LF.")


def encode_tag(payload: SaferPayload) -> str:
    """Encode an MVP `SaferPayload` (`BCN`, `QM`, or `IR`) into `<SAFER247_TAG><BODY>`."""
    # Every SAFER 247 payload requires a validated sender call sign.
    _validate_header_token(payload.sender, MAX_SENDER_LENGTH, "Sender")

    if isinstance(payload, BeaconPayload):
        # Beacons carry no text body — GPS coordinates live in the APRS Layer 3 prefix.
        return f"[BCN|{payload.sender}]"

    if isinstance(payload, QuickMessagePayload):
        # Enforce the 175-char single-line ASCII body limit before framing.
        if len(payload.message) > MAX_BODY_LENGTH:
            raise ValueError(f"Message exceeds {MAX_BODY_LENGTH} characters.")
        validate_ascii_line(payload.message, "Message")
        return f"[QM|{payload.sender}]{payload.message}"

    if isinstance(payload, IncidentReportPayload):
        # Incident reports carry a 1..24 char human-readable type name (baseline or custom)
        # plus a compact report ID and <= 155 char description to stay within 256-byte AX.25.
        inc_type = normalize_incident_type_name(str(payload.incident_type))
        if inc_type is None:
            raise ValueError(
                f"Incident type must be 1..{MAX_INCIDENT_TYPE_LENGTH} printable ASCII characters "
                "without |, [, ], CR, or LF."
            )
        _validate_header_token(payload.report_id, MAX_REPORT_ID_LENGTH, "Report ID")
        if len(payload.description) > MAX_INCIDENT_DESCRIPTION_LENGTH:
            raise ValueError(
                f"Incident description exceeds {MAX_INCIDENT_DESCRIPTION_LENGTH} characters."
            )
        validate_ascii_line(payload.description, "Description")
        return f"[IR|{payload.sender}|{inc_type}|{payload.report_id}]{payload.description}"

    raise TypeError(f"Unsupported payload: {type(payload)!r}")
