from __future__ import annotations

from ..protocol import (
    BeaconPayload,
    IncidentReportPayload,
    IncidentType,
    QuickMessagePayload,
    SaferPayload,
)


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

        inc_type = IncidentType.from_code(parts[2])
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
