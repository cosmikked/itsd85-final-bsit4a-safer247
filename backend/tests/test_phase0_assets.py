"""Phase 0 exit-gate tests: APRS RX codecs (SSTV stripped) and 24-barangay GeoJSON."""

from __future__ import annotations

import json
from pathlib import Path

from app.radio import (
    AprsRx,
    BeaconPayload,
    IncidentReportPayload,
    IncidentType,
    QuickMessagePayload,
    Safer247Packet,
    TextMessagePacket,
)
from app.radio.codecs.safer_tag import decode_tag

DATA_PATH = Path(__file__).resolve().parents[1] / "data" / "san-fernando-barangays.geojson"


def _point_in_ring(lon: float, lat: float, ring: list[list[float]]) -> bool:
    """Ray-casting point-in-polygon check for a single exterior GeoJSON ring."""
    inside = False
    j = len(ring) - 1
    for i in range(len(ring)):
        xi, yi = ring[i][0], ring[i][1]
        xj, yj = ring[j][0], ring[j][1]
        intersects = ((yi > lat) != (yj > lat)) and (
            lon < (xj - xi) * (lat - yi) / (yj - yi) + xi
        )
        if intersects:
            inside = not inside
        j = i
    return inside


def test_decode_bcn_gps() -> None:
    rx = AprsRx()
    pkt = rx.classify_frame("S247", "APRS", (), "/064215h0755.12N/12519.72E>[BCN|UNIT1]")
    assert isinstance(pkt, Safer247Packet)
    assert isinstance(pkt.payload, BeaconPayload)
    assert pkt.payload.sender == "UNIT1"
    assert pkt.location is not None
    assert abs(pkt.location.latitude - 7.918667) < 0.001
    assert abs(pkt.location.longitude - 125.328667) < 0.001


def test_reject_bcn_without_gps() -> None:
    rx = AprsRx()
    pkt = rx.classify_frame("S247", "APRS", (), ":ALL      :[BCN|UNIT1]")
    assert isinstance(pkt, TextMessagePacket)


def test_ignore_non_s247_source_frames() -> None:
    rx = AprsRx()
    assert (
        rx.classify_frame("DU8ABC", "APRS", (), "/064215h0755.12N/12519.72E>[BCN|UNIT1]") is None
    )
    assert rx.classify_frame("UNIT1", "APRS", (), ":ALL      :[QM|UNIT1]Not S247") is None

    # S247 with any SSID (0..15) is accepted
    pkt = rx.classify_frame("S247-1", "APRS", (), ":ALL      :[QM|FIRE-01]Copy HQ")
    assert isinstance(pkt, Safer247Packet)
    assert isinstance(pkt.payload, QuickMessagePayload)
    assert pkt.payload.sender == "FIRE-01"


def test_decode_qm_gps_and_all_fallback() -> None:
    rx = AprsRx()

    gps_pkt = rx.classify_frame(
        "S247", "APRS", (), "/064215h0755.12N/12519.72E-[QM|S247]All units stand by"
    )
    assert isinstance(gps_pkt, Safer247Packet)
    assert isinstance(gps_pkt.payload, QuickMessagePayload)
    assert gps_pkt.payload.message == "All units stand by"

    nogps_pkt = rx.classify_frame("S247", "APRS", (), ":ALL      :[QM|S247]Evacuate Zone B")
    assert isinstance(nogps_pkt, Safer247Packet)
    assert isinstance(nogps_pkt.payload, QuickMessagePayload)
    assert nogps_pkt.location is None
    assert nogps_pkt.payload.message == "Evacuate Zone B"


def test_decode_ir_gps_nogps_and_defensive_img_token() -> None:
    rx = AprsRx()

    # Legacy 3-char codes (`FRE`, `MED`) still decode to canonical baseline names for compatibility
    gps_ir = rx.classify_frame(
        "S247", "APRS", (), "/064500h0755.12N/12519.72E>[IR|UNIT2|FRE|RPT01]Brush fire"
    )
    assert isinstance(gps_ir, Safer247Packet)
    assert isinstance(gps_ir.payload, IncidentReportPayload)
    assert gps_ir.payload.incident_type == IncidentType.FIRE
    assert gps_ir.payload.report_id == "RPT01"
    assert gps_ir.payload.description == "Brush fire"

    nogps_ir_with_img = rx.classify_frame(
        "S247",
        "APRS",
        (),
        ":ALL      :[IR|UNIT2|MED|RPT02|IMG]Two injured near bridge",
    )
    assert isinstance(nogps_ir_with_img, Safer247Packet)
    assert isinstance(nogps_ir_with_img.payload, IncidentReportPayload)
    assert nogps_ir_with_img.payload.incident_type == IncidentType.MEDICAL
    assert nogps_ir_with_img.payload.report_id == "RPT02"
    assert nogps_ir_with_img.payload.description == "Two injured near bridge"


def test_sstv_tags_are_stripped() -> None:
    assert decode_tag("[IMG|UNIT1]photo caption") is None
    assert decode_tag("[IMGEND|UNIT1|RPT01]") is None

    rx = AprsRx()
    pkt = rx.classify_frame("S247", "APRS", (), ":ALL      :[IMG|UNIT1]photo")
    assert isinstance(pkt, TextMessagePacket)


def test_san_fernando_geojson_has_24_barangays_and_halapitan_hq() -> None:
    data = json.loads(DATA_PATH.read_text(encoding="utf-8"))
    assert data["type"] == "FeatureCollection"
    features = data["features"]
    assert len(features) == 24

    by_name = {}
    for feat in features:
        props = feat["properties"]
        name = props["adm4_en"]
        assert props["adm3_psgc"] == 1001318000
        assert props["adm4_psgc"]
        assert feat["geometry"]["type"] in ("Polygon", "MultiPolygon")
        by_name[name] = feat

    assert "Halapitan" in by_name
    halapitan_ring = by_name["Halapitan"]["geometry"]["coordinates"][0]
    assert _point_in_ring(lon=125.3286, lat=7.9186, ring=halapitan_ring)
