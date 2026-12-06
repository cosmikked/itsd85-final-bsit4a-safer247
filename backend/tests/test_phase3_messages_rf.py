"""Phase 3 (Increment 3.5) integration tests: Messages, Resend, RF Ingest, Dedup, SSE."""

from __future__ import annotations

import uuid
from collections.abc import Iterator
from datetime import UTC, datetime

import httpx
import pytest
from fastapi.testclient import TestClient
from sqlalchemy import func, select

from app.core.config import get_settings
from app.core.rate_limit import login_rate_limiter
from app.db.models import IncidentNote, IncidentReport, Message, Responder
from app.db.session import get_session_factory, reset_db_caches
from app.main import create_app
from app.radio import (
    AprsTx,
    BeaconPayload,
    GeoPoint,
    IncidentReportPayload,
    QuickMessagePayload,
)

HQ_POINT = GeoPoint(latitude=7.9186, longitude=125.3286)


@pytest.fixture(autouse=True)
def _reset_caches() -> Iterator[None]:
    get_settings.cache_clear()
    reset_db_caches()
    login_rate_limiter.clear_all()
    yield
    login_rate_limiter.clear_all()
    get_settings.cache_clear()
    reset_db_caches()


def _client() -> TestClient:
    return TestClient(create_app())


def _auth_headers(client: TestClient, username: str, password: str) -> dict[str, str]:
    resp = client.post(
        "/api/v1/auth/login",
        json={"username": username, "password": password},
    )
    assert resp.status_code == 200, resp.text
    return {"Authorization": f"Bearer {resp.json()['access_token']}"}


class _FakeResponse:
    def __init__(self, status_code: int, *, content: bytes = b"", json_data: dict | None = None):
        self.status_code = status_code
        self.content = content
        self._json_data = json_data or {}

    def json(self) -> dict:
        return self._json_data


def test_messages_send_and_resend_with_t3_fallback(monkeypatch: pytest.MonkeyPatch) -> None:
    cfg = get_settings()
    client = _client()
    disp_headers = _auth_headers(
        client, cfg.seed_dispatcher_username, cfg.seed_dispatcher_password
    )

    created_msg_id: str | None = None
    try:
        # 1. Send outgoing broadcast while rf-gateway returns valid RIFF WAV -> audio_complete
        fake_wav = b"RIFF\x24\x00\x00\x00WAVEfmt "
        monkeypatch.setattr(
            httpx,
            "post",
            lambda *_args, **_kwargs: _FakeResponse(200, content=fake_wav),
        )
        send_resp = client.post(
            "/api/v1/messages",
            headers=disp_headers,
            json={"body": "Test broadcast to all units", "use_gps": True},
        )
        assert send_resp.status_code == 201
        body = send_resp.json()
        created_msg_id = body["message"]["id"]
        assert send_resp.headers["Location"] == f"/api/v1/messages/{created_msg_id}"
        assert body["rf_gateway_offline"] is False
        assert body["audio_wav_base64"] is not None
        assert body["message"]["transmission_status"] == "audio_complete"
        assert body["message"]["attempt_count"] == 1

        # 2. Resend while rf-gateway is offline -> T3 graceful queued fallback, attempt #2
        def _offline_post(*_args: object, **_kwargs: object) -> object:
            raise httpx.ConnectError("rf-gateway offline")

        monkeypatch.setattr(httpx, "post", _offline_post)
        resend_resp = client.post(
            f"/api/v1/messages/{created_msg_id}/resend",
            headers=disp_headers,
        )
        assert resend_resp.status_code == 200
        resend_body = resend_resp.json()
        assert resend_body["rf_gateway_offline"] is True
        assert resend_body["audio_wav_base64"] is None
        assert resend_body["message"]["transmission_status"] == "queued"
        assert resend_body["message"]["attempt_count"] == 2
        assert len(resend_body["message"]["attempts"]) == 2

        # 3. The list carries every attempt too, so the Channels thread can show one bubble each
        list_resp = client.get(
            "/api/v1/messages",
            headers=disp_headers,
            params={"q": "Test broadcast to all units"},
        )
        assert list_resp.status_code == 200
        listed = next(m for m in list_resp.json()["data"] if m["id"] == created_msg_id)
        assert [a["attempt_number"] for a in listed["attempts"]] == [1, 2]
        assert [a["status"] for a in listed["attempts"]] == ["audio_complete", "queued"]
    finally:
        if created_msg_id is not None:
            with get_session_factory()() as db:
                msg = db.get(Message, uuid.UUID(created_msg_id))
                if msg is not None:
                    db.delete(msg)
                    db.commit()


def test_messages_list_exclude_kind_hides_beacons_but_keeps_rows_without_a_kind() -> None:
    cfg = get_settings()
    client = _client()
    headers = _auth_headers(client, cfg.seed_dispatcher_username, cfg.seed_dispatcher_password)

    marker = f"exclude-kind-{uuid.uuid4().hex[:8]}"
    now = datetime.now(UTC)
    rows = [
        Message(
            direction="incoming",
            body=f"{marker} beacon",
            decoded_payload={"kind": "beacon"},
            transmission_status="received",
            received_at=now,
        ),
        Message(
            direction="incoming",
            body=f"{marker} chat",
            decoded_payload={"kind": "quick_message"},
            transmission_status="received",
            received_at=now,
        ),
        Message(
            direction="incoming",
            body=f"{marker} no kind",
            decoded_payload=None,
            transmission_status="received",
            received_at=now,
        ),
    ]
    with get_session_factory()() as db:
        db.add_all(rows)
        db.commit()
        ids = [r.id for r in rows]
    try:
        everything = client.get(f"/api/v1/messages?q={marker}", headers=headers)
        assert everything.status_code == 200
        assert everything.json()["meta"]["total"] == 3

        filtered = client.get(
            f"/api/v1/messages?q={marker}&exclude_kind=beacon,incident_report", headers=headers
        )
        assert filtered.status_code == 200
        bodies = {m["body"] for m in filtered.json()["data"]}
        assert bodies == {f"{marker} chat", f"{marker} no kind"}
        assert filtered.json()["meta"]["total"] == 2
    finally:
        with get_session_factory()() as db:
            for message_id in ids:
                msg = db.get(Message, message_id)
                if msg is not None:
                    db.delete(msg)
            db.commit()


def test_rf_audio_ingest_s247_filter_dedup_ack_and_inactive_flags(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    cfg = get_settings()
    client = _client()
    disp_headers = _auth_headers(
        client, cfg.seed_dispatcher_username, cfg.seed_dispatcher_password
    )
    now = datetime.now(UTC)

    # Build real AX.25 frames matching rf-gateway `/decode-audio` output
    foreign_tx = AprsTx(source="DU8ABC", destination="APRS")
    safer_tx = AprsTx(source="S247", destination="APRS", symbol="/>")

    foreign_frame = foreign_tx.encode_packet(
        QuickMessagePayload(sender="HAM-1", message="73 from Bukidnon"),
        location=HQ_POINT,
        timestamp=now,
    )
    unregistered_ir = safer_tx.encode_packet(
        IncidentReportPayload(
            sender="VOLUNTEER-9",
            incident_type="Sinkhole",
            report_id="RPT-NEW999",
            description="Road edge collapsed near Halapitan bridge",
        ),
        location=HQ_POINT,
        timestamp=now,
    )
    qm_echo = safer_tx.encode_packet(
        QuickMessagePayload(sender="VOLUNTEER-9", message="Need rope and cones"),
        location=HQ_POINT,
        timestamp=now,
    )
    ack_qm = safer_tx.encode_packet(
        QuickMessagePayload(sender="FIRE-01", message="ACK RPT-NEW999 En route now"),
        location=HQ_POINT,
        timestamp=now,
    )
    inactive_bcn = safer_tx.encode_packet(
        BeaconPayload(sender="SAR-01"),
        location=HQ_POINT,
        timestamp=now,
    )

    decoded_frames = [
        {"ax25_hex": foreign_frame.ax25_bytes.hex()},
        {"ax25_hex": unregistered_ir.ax25_bytes.hex()},
        {"ax25_hex": unregistered_ir.ax25_bytes.hex()},  # Retransmit of RPT-NEW999 -> deduped
        {"ax25_hex": qm_echo.ax25_bytes.hex()},
        {"ax25_hex": qm_echo.ax25_bytes.hex()},  # 15s echo -> suppressed
        {"ax25_hex": ack_qm.ax25_bytes.hex()},
        {"ax25_hex": inactive_bcn.ax25_bytes.hex()},
    ]

    created_msg_ids: list[str] = []
    try:
        # Temporarily deactivate SAR-01: its packets must still be persisted (no drop, no badge)
        with get_session_factory()() as db:
            sar01 = db.scalar(select(Responder).where(Responder.call_sign == "SAR-01"))
            assert sar01 is not None
            sar01.is_active = False
            db.commit()

        monkeypatch.setattr(
            httpx,
            "post",
            lambda *_args, **_kwargs: _FakeResponse(
                200,
                json_data={"mode": "wav", "frames": decoded_frames},
            ),
        )

        ingest_resp = client.post(
            "/api/v1/rf/audio-ingest?mode=wav",
            headers={**disp_headers, "Content-Type": "audio/wav"},
            content=b"RIFF\x24\x00\x00\x00WAVEfmt ",
        )
        assert ingest_resp.status_code == 200, ingest_resp.text
        summary = ingest_resp.json()

        assert summary["decoded_frames"] == 7
        assert summary["ignored_non_s247"] == 1
        assert summary["created_incidents"] == 1
        assert summary["deduped_incidents"] == 1
        assert summary["deduped_echoes"] == 1
        assert summary["created_beacons"] == 1
        assert summary["auto_notes"] == 1
        # 1 IR + 1 QM + 1 ACK QM + 1 BCN = 4 messages created
        assert summary["created_messages"] == 4

        created_msg_ids = [ev["message_id"] for ev in summary["events"] if "message_id" in ev]

        ir_event = next(ev for ev in summary["events"] if ev["kind"] == "incident_report")
        assert ir_event["call_sign"] == "VOLUNTEER-9"
        assert ir_event["is_unregistered"] is True
        assert ir_event["is_unlisted_type"] is True
        assert ir_event["barangay_name"] == "Halapitan"

        bcn_event = next(ev for ev in summary["events"] if ev["kind"] == "beacon")
        assert bcn_event["call_sign"] == "SAR-01"
        assert "is_inactive" not in bcn_event  # deactivated responders carry no warning badge

        # Verify persisted incident + automated RF ACK note (`user_id IS NULL`)
        inc_detail = client.get(
            f"/api/v1/incident-reports/{ir_event['incident_id']}",
            headers=disp_headers,
        ).json()
        assert inc_detail["is_unlisted_type"] is True
        assert inc_detail["raw_incident_type_name"] == "Sinkhole"
        assert inc_detail["reporter_is_registered"] is False
        assert any(
            n["user_id"] is None and "[RF ACK from FIRE-01]" in n["note"]
            for n in inc_detail["notes"]
        )

        # Verify offline rf-gateway returns unified 503 error
        def _offline_post(*_args: object, **_kwargs: object) -> object:
            raise httpx.ConnectError("offline")

        monkeypatch.setattr(httpx, "post", _offline_post)
        offline_resp = client.post(
            "/api/v1/rf/audio-ingest",
            headers={**disp_headers, "Content-Type": "application/octet-stream"},
            content=b"\x00\x00" * 16,
        )
        assert offline_resp.status_code == 503
        assert offline_resp.json()["error"]["code"] == "RF_GATEWAY_OFFLINE"

        # Verify SSE endpoint opens cleanly
        sse_resp = client.get("/api/v1/rf/events?once=true", headers=disp_headers)
        assert sse_resp.status_code == 200
        assert "text/event-stream" in sse_resp.headers["content-type"]
        assert ": connected" in sse_resp.text
    finally:
        with get_session_factory()() as db:
            sar01 = db.scalar(select(Responder).where(Responder.call_sign == "SAR-01"))
            if sar01 is not None:
                sar01.is_active = True
                if created_msg_ids:
                    # Clean up the latest beacon timestamp on SAR-01 safely
                    latest_bcn = db.execute(
                        select(func.max(Message.received_at)).where(
                            Message.sender_responder_id == sar01.id
                        )
                    ).scalar_one_or_none()
                    if latest_bcn is not None:
                        sar01.last_seen_at = latest_bcn

            rep = db.scalar(
                select(IncidentReport).where(IncidentReport.report_code == "RPT-NEW999")
            )
            if rep is not None:
                for note in db.scalars(
                    select(IncidentNote).where(IncidentNote.incident_report_id == rep.id)
                ).all():
                    db.delete(note)
                db.delete(rep)

            for mid in created_msg_ids:
                msg = db.get(Message, uuid.UUID(mid))
                if msg is not None:
                    db.delete(msg)

            vol = db.scalar(select(Responder).where(Responder.call_sign == "VOLUNTEER-9"))
            if vol is not None:
                db.delete(vol)
            db.commit()
