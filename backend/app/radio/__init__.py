"""SAFER 247 Layer 3/4 APRS protocol definitions, RX/TX orchestrators, and codecs."""

from .aprs_rx import AprsRx
from .aprs_tx import AprsTx
from .codecs.safer_tag import (
    MAX_BODY_LENGTH,
    MAX_INCIDENT_DESCRIPTION_LENGTH,
    generate_report_id,
)
from .protocol import (
    APRS_PID,
    LEGACY_INCIDENT_TYPE_ALIASES,
    MAX_INCIDENT_TYPE_LENGTH,
    SAFER247_NETWORK_SOURCE,
    AprsPacket,
    BeaconPayload,
    EncodedTxPacket,
    GeoPoint,
    IncidentReportPayload,
    IncidentType,
    OtherPacket,
    PositionPacket,
    QuickMessagePayload,
    Safer247Packet,
    SaferPayload,
    TextMessagePacket,
    normalize_incident_type_name,
)

__all__ = [
    "APRS_PID",
    "LEGACY_INCIDENT_TYPE_ALIASES",
    "MAX_BODY_LENGTH",
    "MAX_INCIDENT_DESCRIPTION_LENGTH",
    "MAX_INCIDENT_TYPE_LENGTH",
    "SAFER247_NETWORK_SOURCE",
    "AprsPacket",
    "AprsRx",
    "AprsTx",
    "BeaconPayload",
    "EncodedTxPacket",
    "GeoPoint",
    "IncidentReportPayload",
    "IncidentType",
    "OtherPacket",
    "PositionPacket",
    "QuickMessagePayload",
    "Safer247Packet",
    "SaferPayload",
    "TextMessagePacket",
    "generate_report_id",
    "normalize_incident_type_name",
]
