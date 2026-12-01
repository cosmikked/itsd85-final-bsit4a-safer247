from __future__ import annotations

from dataclasses import dataclass
from enum import StrEnum
from typing import Literal

APRS_PID = 0xF0  # AX.25 Protocol ID (used by APRS UI frames)
SAFER247_NETWORK_SOURCE = "S247"  # Fixed AX.25 source call sign identifying SAFER 247 traffic
MAX_INCIDENT_TYPE_LENGTH = 24  # Max `<TYPE_NAME>` chars on wire (`253 <= 256` AX.25 bytes)

_FORBIDDEN_TYPE_CHARS = set("|[]\r\n")


class IncidentType(StrEnum):
    """5 baseline `is_system=true` RF incident types matching mobile/aprs-core defaults."""

    FIRE = "Fire"
    FLOOD = "Flood"
    VEHICULAR = "Vehicular Accident"
    MEDICAL = "Medical"
    LANDSLIDE = "Landslide"

    @property
    def display_name(self) -> str:
        return self.value

    @property
    def legacy_code(self) -> str:
        return {
            IncidentType.FIRE: "FRE",
            IncidentType.FLOOD: "FLD",
            IncidentType.VEHICULAR: "VEH",
            IncidentType.MEDICAL: "MED",
            IncidentType.LANDSLIDE: "LND",
        }[self]

    @classmethod
    def from_value(cls, value: str) -> IncidentType | None:
        cleaned = value.strip()
        upper = cleaned.upper()
        if upper in LEGACY_INCIDENT_TYPE_ALIASES:
            return LEGACY_INCIDENT_TYPE_ALIASES[upper]
        for member in cls:
            if member.value.upper() == upper:
                return member
        return None


# Legacy 3-char wire codes accepted on RX so unmodified Android `ir_gps.wav` fixtures still decode.
LEGACY_INCIDENT_TYPE_ALIASES: dict[str, IncidentType] = {
    "FRE": IncidentType.FIRE,
    "FLD": IncidentType.FLOOD,
    "VEH": IncidentType.VEHICULAR,
    "MED": IncidentType.MEDICAL,
    "LND": IncidentType.LANDSLIDE,
}


def normalize_incident_type_name(raw: str) -> IncidentType | str | None:
    """Validate and normalize a 1..24 char printable ASCII RF incident type name.

    - Maps the 5 baseline names (case-insensitive) and legacy 3-char aliases
      (`FRE`, `FLD`, `VEH`, `MED`, `LND`) to canonical `IncidentType` members.
    - Accepts any other valid 1..24 char single-line printable ASCII name
      (excluding `|`, `[`, `]`, CR, LF) such as `"Earthquake"` or `"Sinkhole"`.
    - Returns `None` only when the value is blank, > 24 chars, non-ASCII, or
      contains header delimiter characters.
    """
    cleaned = raw.strip()
    if not cleaned or len(cleaned) > MAX_INCIDENT_TYPE_LENGTH:
        return None
    if any(not (0x20 <= ord(ch) <= 0x7E) or ch in _FORBIDDEN_TYPE_CHARS for ch in cleaned):
        return None
    baseline = IncidentType.from_value(cleaned)
    return baseline if baseline is not None else cleaned


@dataclass(frozen=True)
class GeoPoint:
    latitude: float
    longitude: float


# ==========================================================
# SAFER 247 Layer 4 payloads (MVP: [BCN], [QM], [IR] — no SSTV)
# ==========================================================


@dataclass(frozen=True)
class BeaconPayload:
    sender: str
    kind: Literal["beacon"] = "beacon"


@dataclass(frozen=True)
class QuickMessagePayload:
    sender: str
    message: str
    kind: Literal["quick_message"] = "quick_message"


@dataclass(frozen=True)
class IncidentReportPayload:
    sender: str
    incident_type: str
    report_id: str
    description: str
    kind: Literal["incident_report"] = "incident_report"


SaferPayload = BeaconPayload | QuickMessagePayload | IncidentReportPayload


# ==========================================================
# Decoded APRS packet variants accepted by SAFER 247
# ==========================================================


@dataclass(frozen=True)
class Safer247Packet:
    source_call: str
    dest_call: str
    raw_info: str
    digipeaters: tuple[str, ...]
    tnc2: str
    payload: SaferPayload
    location: GeoPoint | None = None
    timestamp: str | None = None
    symbol: str | None = None
    packet_kind: Literal["safer247"] = "safer247"


@dataclass(frozen=True)
class PositionPacket:
    source_call: str
    dest_call: str
    raw_info: str
    latitude: float
    longitude: float
    symbol: str
    comment: str
    timestamp: str | None = None
    tnc2: str = ""
    packet_kind: Literal["position"] = "position"


@dataclass(frozen=True)
class TextMessagePacket:
    source_call: str
    dest_call: str
    raw_info: str
    addressee: str
    message_text: str
    tnc2: str = ""
    packet_kind: Literal["text_message"] = "text_message"


@dataclass(frozen=True)
class OtherPacket:
    source_call: str
    dest_call: str
    raw_info: str
    tnc2: str = ""
    packet_kind: Literal["other"] = "other"


AprsPacket = Safer247Packet | PositionPacket | TextMessagePacket | OtherPacket


# ==========================================================
# Encoded APRS packet transmitted by SAFER 247
# ==========================================================

@dataclass(frozen=True)
class EncodedTxPacket:
    """Encoded outgoing APRS packet ready for AFSK modulation or KISS TX."""

    info_field: str
    tnc2: str
    ax25_bytes: bytes
