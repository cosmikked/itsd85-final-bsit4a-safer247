"""Phase 1 (Increment 1.1) unit tests: bidirectional APRS codecs and AprsTx."""

from __future__ import annotations

from datetime import UTC, datetime

import pytest

from app.radio import (
    AprsRx,
    AprsTx,
    BeaconPayload,
    GeoPoint,
    IncidentReportPayload,
    IncidentType,
    QuickMessagePayload,
    Safer247Packet,
    TextMessagePacket,
    generate_report_id,
)
from app.radio.codecs.position import format_decimal_to_dm
from app.radio.codecs.safer_tag import (
    MAX_BODY_LENGTH,
    MAX_INCIDENT_DESCRIPTION_LENGTH,
    decode_tag,
)

HQ_POINT = GeoPoint(latitude=7.9186, longitude=125.3286)
FIXED_TS = datetime(2026, 11, 29, 6, 42, 15, tzinfo=UTC)


def test_roundtrip_quick_message_with_gps() -> None:
    tx = AprsTx(source="S247", destination="APRS", symbol="/-")
    rx = AprsRx()

    payload = QuickMessagePayload(
        sender="Command Center",
        message="Ambulance en route to Halapitan",
    )
    encoded = tx.encode_packet(payload, location=HQ_POINT, timestamp=FIXED_TS)

    assert encoded.info_field == (
        "/064215h0755.12N/12519.72E-[QM|Command Center]Ambulance en route to Halapitan"
    )
    assert encoded.tnc2 == f"S247>APRS:{encoded.info_field}"

    # Verify AX.25 destination SSID byte has Command/Response bit set (0xE0) matching Ax25Frame.kt
    assert encoded.ax25_bytes[6] == 0xE0

    decoded = rx.decode_ax25(encoded.ax25_bytes)
    assert isinstance(decoded, Safer247Packet)
    assert isinstance(decoded.payload, QuickMessagePayload)
    assert decoded.payload == payload
    assert decoded.symbol == "/-"
    assert decoded.timestamp == "064215h"
    assert decoded.location is not None
    assert abs(decoded.location.latitude - HQ_POINT.latitude) < 0.001
    assert abs(decoded.location.longitude - HQ_POINT.longitude) < 0.001


def test_roundtrip_quick_message_nogps_fallback() -> None:
    tx = AprsTx()
    rx = AprsRx()

    payload = QuickMessagePayload(sender="S247", message="Evacuate Zone B immediately")
    encoded = tx.encode_packet(payload, location=None)

    assert encoded.info_field == ":ALL      :[QM|S247]Evacuate Zone B immediately"
    decoded = rx.decode_ax25(encoded.ax25_bytes)
    assert isinstance(decoded, Safer247Packet)
    assert decoded.payload == payload
    assert decoded.location is None


def test_roundtrip_beacon_and_reject_beacon_without_gps() -> None:
    tx = AprsTx(symbol="/>")
    rx = AprsRx()

    payload = BeaconPayload(sender="UNIT-1")
    encoded = tx.encode_packet(payload, location=HQ_POINT, timestamp=FIXED_TS)
    assert encoded.info_field == "/064215h0755.12N/12519.72E>[BCN|UNIT-1]"

    decoded = rx.decode_ax25(encoded.ax25_bytes)
    assert isinstance(decoded, Safer247Packet)
    assert decoded.payload == payload

    with pytest.raises(ValueError, match="GPS GeoPoint"):
        tx.encode_packet(payload, location=None)


@pytest.mark.parametrize("inc_type", list(IncidentType))
def test_roundtrip_incident_reports_all_five_types(inc_type: IncidentType) -> None:
    tx = AprsTx(digipeaters=("WIDE1-1",))
    rx = AprsRx()

    report_id = generate_report_id()
    assert report_id.startswith("RPT-")
    assert len(report_id) == 10

    payload = IncidentReportPayload(
        sender="Responder Alpha",
        incident_type=inc_type,
        report_id=report_id,
        description=f"Test {inc_type.display_name} alert",
    )
    encoded = tx.encode_packet(payload, location=HQ_POINT, timestamp=FIXED_TS)
    assert ",WIDE1-1:" in encoded.tnc2

    decoded = rx.decode_ax25(encoded.ax25_bytes)
    assert isinstance(decoded, Safer247Packet)
    assert decoded.digipeaters == ("WIDE1-1",)
    assert decoded.payload == payload


def test_encode_plain_message_roundtrip() -> None:
    tx = AprsTx()
    rx = AprsRx()

    encoded = tx.encode_plain_message("Radio check 1-2-3")
    decoded = rx.decode_ax25(encoded.ax25_bytes)
    assert isinstance(decoded, TextMessagePacket)
    assert decoded.addressee == "ALL"
    assert decoded.message_text == "Radio check 1-2-3"


def test_coordinate_minute_carryover_and_bounds() -> None:
    # 7.99999 deg -> 7 deg 59.9994' -> rounds cleanly to 08 deg 00.00' N (not 0760.00N!)
    assert format_decimal_to_dm(7.99999, is_lat=True) == "0800.00N"
    assert format_decimal_to_dm(-125.5, is_lat=False) == "12530.00W"

    with pytest.raises(ValueError, match="out of bounds"):
        format_decimal_to_dm(91.0, is_lat=True)
    with pytest.raises(ValueError, match="out of bounds"):
        format_decimal_to_dm(-181.0, is_lat=False)


def test_validation_rules_max_length_and_ascii() -> None:
    tx = AprsTx()

    # Exact 175-char body succeeds
    max_msg = QuickMessagePayload(sender="Responder Alpha 12345678", message="A" * MAX_BODY_LENGTH)
    encoded = tx.encode_packet(max_msg, location=HQ_POINT, timestamp=FIXED_TS)
    assert len(encoded.info_field) <= 256

    # 176-char body rejected
    with pytest.raises(ValueError, match="175"):
        tx.encode_packet(
            QuickMessagePayload(sender="S247", message="A" * (MAX_BODY_LENGTH + 1)),
            location=HQ_POINT,
        )

    # Newlines or forbidden header characters rejected
    with pytest.raises(ValueError, match="printable ASCII"):
        tx.encode_packet(QuickMessagePayload(sender="S247", message="Line 1\nLine 2"))

    with pytest.raises(ValueError, match="cannot contain"):
        tx.encode_packet(QuickMessagePayload(sender="BAD|NAME", message="Hi"))

    # Sender > 24 chars rejected
    with pytest.raises(ValueError, match="1..24"):
        tx.encode_packet(QuickMessagePayload(sender="X" * 25, message="Hi"))


@pytest.mark.parametrize(
    ("raw_type", "expected_type"),
    [
        ("Earthquake", "Earthquake"),
        ("Sinkhole", "Sinkhole"),
        ("Chemical / Hazmat Spill", "Chemical / Hazmat Spill"),
        ("fire", IncidentType.FIRE),
        ("FRE", IncidentType.FIRE),
        ("veh", IncidentType.VEHICULAR),
    ],
)
def test_roundtrip_dynamic_human_readable_incident_types(
    raw_type: str, expected_type: str
) -> None:
    tx = AprsTx()
    rx = AprsRx()

    payload = IncidentReportPayload(
        sender="FIRE-01",
        incident_type=raw_type,
        report_id="RPT-9K2M1A",
        description="Bridge abutment cracked after tremor",
    )
    encoded = tx.encode_packet(payload, location=HQ_POINT, timestamp=FIXED_TS)
    assert f"[IR|FIRE-01|{expected_type}|RPT-9K2M1A]" in encoded.info_field

    decoded = rx.decode_ax25(encoded.ax25_bytes)
    assert isinstance(decoded, Safer247Packet)
    assert isinstance(decoded.payload, IncidentReportPayload)
    assert decoded.payload.incident_type == expected_type
    assert decoded.payload.report_id == "RPT-9K2M1A"
    assert decoded.payload.description == "Bridge abutment cracked after tremor"


def test_decode_dynamic_incident_type_with_img_and_256_byte_budget() -> None:
    rx = AprsRx()
    pkt = rx.classify_frame(
        "S247",
        "APRS",
        (),
        ":ALL      :[IR|FIRE-01|Earthquake|RPT-9K2M1A|IMG]Cracked school wall",
    )
    assert isinstance(pkt, Safer247Packet)
    assert isinstance(pkt.payload, IncidentReportPayload)
    assert pkt.payload.incident_type == "Earthquake"
    assert pkt.payload.description == "Cracked school wall"

    # Worst-case [IR] frame: 24-char sender + 24-char type + 12-char report ID + 155-char body
    tx = AprsTx()
    max_ir = IncidentReportPayload(
        sender="RESPONDER-ALPHA-12345678",
        incident_type="A" * 24,
        report_id="RPT-12345678",
        description="D" * MAX_INCIDENT_DESCRIPTION_LENGTH,
    )
    encoded = tx.encode_packet(max_ir, location=HQ_POINT, timestamp=FIXED_TS)
    assert len(encoded.info_field.encode("latin-1")) <= 256

    # 156-char [IR] description rejected
    with pytest.raises(ValueError, match="155"):
        tx.encode_packet(
            IncidentReportPayload(
                sender="FIRE-01",
                incident_type="Earthquake",
                report_id="RPT-01",
                description="D" * (MAX_INCIDENT_DESCRIPTION_LENGTH + 1),
            ),
            location=HQ_POINT,
            timestamp=FIXED_TS,
        )


@pytest.mark.parametrize(
    "bad_type",
    ["", "   ", "X" * 25, "Bad|Type", "Bad[Type", "Bad]Type", "Line1\nLine2"],
)
def test_reject_invalid_incident_type_names(bad_type: str) -> None:
    assert decode_tag(f"[IR|FIRE-01|{bad_type}|RPT-01]Test") is None

    tx = AprsTx()
    bad_payload = IncidentReportPayload(
        sender="FIRE-01",
        incident_type=bad_type,
        report_id="RPT-01",
        description="Test",
    )
    with pytest.raises(ValueError, match="1..24 printable ASCII"):
        tx.encode_packet(bad_payload, location=HQ_POINT, timestamp=FIXED_TS)


def test_rx_drops_non_s247_ax25_binary_frames() -> None:
    rx = AprsRx()
    foreign_tx = AprsTx(source="DU8ABC", destination="APRS")
    foreign_pkt = foreign_tx.encode_packet(
        QuickMessagePayload(sender="HAM-1", message="73 from Bukidnon"),
        location=HQ_POINT,
        timestamp=FIXED_TS,
    )
    assert rx.decode_ax25(foreign_pkt.ax25_bytes) is None

    safer_ssid_tx = AprsTx(source="S247-2", destination="APRS")
    safer_pkt = safer_ssid_tx.encode_packet(
        QuickMessagePayload(sender="FIRE-01", message="Copy HQ"),
        location=HQ_POINT,
        timestamp=FIXED_TS,
    )
    decoded = rx.decode_ax25(safer_pkt.ax25_bytes)
    assert isinstance(decoded, Safer247Packet)
    assert decoded.source_call == "S247-2"
