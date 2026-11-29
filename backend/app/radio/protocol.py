from __future__ import annotations

from dataclasses import dataclass
from enum import StrEnum
from typing import Literal

APRS_PID = 0xF0  # AX.25 Protocol ID (used by APRS UI frames)


class IncidentType(StrEnum):
    """Fixed RF protocol incident type codes matching mobile/aprs-core."""

    FIRE = "FRE"
    FLOOD = "FLD"
    VEHICULAR = "VEH"
    MEDICAL = "MED"
    LANDSLIDE = "LND"

    @property
    def display_name(self) -> str:
        return {
            IncidentType.FIRE: "Fire",
            IncidentType.FLOOD: "Flood",
            IncidentType.VEHICULAR: "Vehicular Accident",
            IncidentType.MEDICAL: "Medical",
            IncidentType.LANDSLIDE: "Landslide",
        }[self]

    @classmethod
    def from_code(cls, code: str) -> IncidentType | None:
        cleaned = code.strip().upper()
        for member in cls:
            if member.value == cleaned:
                return member
        return None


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
    incident_type: IncidentType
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
