from __future__ import annotations

import re
from dataclasses import dataclass

# Regex pattern for uncompressed APRS position report
_UNCOMPRESSED_POS_RE = re.compile(
    r"^([!=/@])(\d{4}\.\d{2})([NS])(.)(\d{5}\.\d{2})([EW])(.)(.*)$"
)


@dataclass(frozen=True)
class ParsedPosition:
    """Decoded components of an APRS uncompressed position report.

    Attributes:
        latitude: Latitude in signed decimal degrees (negative for South).
        longitude: Longitude in signed decimal degrees (negative for West).
        symbol: Two-character APRS symbol (table char + code char, e.g., "/>").
        comment: Trimmed trailing comment text (e.g., SAFER 247 tag and body).
        timestamp: Optional 7-character APRS timestamp (e.g., "064215h"), or None.
    """

    latitude: float
    longitude: float
    symbol: str
    comment: str
    timestamp: str | None = None


def _dm_to_decimal(dm: str, hemisphere: str) -> float:
    """Convert an APRS degrees-and-decimal-minutes coordinate to decimal degrees."""
    deg_digits = 3 if len(dm) >= 8 else 2  # DDDMM.mm for lon, DDMM.mm for lat
    degrees = int(dm[:deg_digits])
    minutes = float(dm[deg_digits:])
    value = degrees + minutes / 60.0

    if hemisphere.upper() in ("S", "W"):
        value = -value
    return value


def parse_position(info_field: str) -> ParsedPosition | None:
    """Parse a timestamped or untimestamped APRS uncompressed position report."""
    info = info_field.rstrip("\r\n")
    if not info:
        return None

    timestamp: str | None = None
    # Check for leading /HHMMSSh or @DDHHMMz timestamp
    if len(info) > 8 and info[0] in ("/", "@"):
        ts = info[1:8]
        if ts[:6].isdigit() and ts[6] in ("z", "h", "/"):
            timestamp = ts
            info = "!" + info[8:]

    match = _UNCOMPRESSED_POS_RE.match(info)
    if not match:
        return None

    lat = _dm_to_decimal(match.group(2), match.group(3))
    lon = _dm_to_decimal(match.group(5), match.group(6))
    symbol = match.group(4) + match.group(7)
    comment = match.group(8).strip()

    return ParsedPosition(
        latitude=lat,
        longitude=lon,
        symbol=symbol,
        comment=comment,
        timestamp=timestamp,
    )
