"""Phase 3 (Increment 3.4) integration tests: Incidents, Nearest Responders, Dispatch, Dashboard."""

from __future__ import annotations

import uuid
from collections.abc import Iterator

import httpx
import pytest
from fastapi.testclient import TestClient

from app.api import dashboard as dashboard_module
from app.core.config import get_settings
from app.core.rate_limit import login_rate_limiter
from app.db.models import Message
from app.db.session import get_session_factory, reset_db_caches
from app.main import create_app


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


def test_incident_lifecycle_postgis_dispatch_and_t3_fallback(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    cfg = get_settings()
    client = _client()
    admin_headers = _auth_headers(client, cfg.seed_admin_username, cfg.seed_admin_password)
    disp_headers = _auth_headers(
        client, cfg.seed_dispatcher_username, cfg.seed_dispatcher_password
    )

    fire_resp = client.get("/api/v1/incident-types?q=Fire", headers=disp_headers)
    fire_id = next(t["id"] for t in fire_resp.json()["data"] if t["name"] == "Fire")

    created_incident_id: str | None = None
    created_msg_id: str | None = None
    try:
        # 1. Create manual incident at HQ (7.9186, 125.3286) -> ST_Contains resolves Halapitan
        create_resp = client.post(
            "/api/v1/incident-reports",
            headers=disp_headers,
            json={
                "incident_type_id": fire_id,
                "lat": 7.9186,
                "lng": 125.3286,
                "location_description": "Near Halapitan Municipal Hall",
                "details": "Electrical transformer sparking near pole",
            },
        )
        assert create_resp.status_code == 201
        created = create_resp.json()
        created_incident_id = created["id"]
        assert create_resp.headers["Location"] == f"/api/v1/incident-reports/{created_incident_id}"
        assert created["barangay_name"] == "Halapitan"
        assert created["status"] == "open"
        assert created["source"] == "manual"

        # 2. PostGIS ST_Distance nearest active responders (FIRE-01 is in Halapitan)
        nearest_resp = client.get(
            f"/api/v1/incident-reports/{created_incident_id}/nearest-responders?limit=5",
            headers=disp_headers,
        )
        assert nearest_resp.status_code == 200
        nearest_body = nearest_resp.json()
        assert nearest_body["incident_has_location"] is True
        ranked = nearest_body["data"]
        assert len(ranked) >= 5
        distances = [item["distance_meters"] for item in ranked]
        assert distances == sorted(distances)
        # Dev DBs may hold extra auto-created responders (e.g. from phone tests), so only
        # require that the seeded FIRE-01 unit is ranked, not that it is first.
        fire_unit = next(item for item in ranked if item["call_sign"] == "FIRE-01")
        fire_responder_id = fire_unit["responder_id"]

        # 3. Simple Dispatch while rf-gateway is offline -> T3 graceful queued fallback
        def _offline_post(*_args: object, **_kwargs: object) -> object:
            raise httpx.ConnectError("rf-gateway offline")

        monkeypatch.setattr(httpx, "post", _offline_post)
        dispatch_resp = client.post(
            f"/api/v1/incident-reports/{created_incident_id}/dispatch",
            headers=disp_headers,
            json={
                "assigned_responder_id": fire_responder_id,
                "send_aprs_dispatch": True,
            },
        )
        assert dispatch_resp.status_code == 200
        dispatch_body = dispatch_resp.json()
        assert dispatch_body["rf_gateway_offline"] is True
        assert dispatch_body["audio_wav_base64"] is None
        assert dispatch_body["incident"]["status"] == "dispatched"
        assert dispatch_body["incident"]["assigned_responder_call_sign"] == "FIRE-01"
        assert dispatch_body["dispatch_message"]["transmission_status"] == "queued"
        assert dispatch_body["dispatch_message"]["body"].startswith("DISPATCH FIRE-01:")
        created_msg_id = dispatch_body["dispatch_message"]["id"]

        # 4. Append operational note -> 201 + Location
        note_resp = client.post(
            f"/api/v1/incident-reports/{created_incident_id}/notes",
            headers=disp_headers,
            json={"note": "Power co-op notified for line isolation."},
        )
        assert note_resp.status_code == 201
        note_id = note_resp.json()["id"]
        assert (
            note_resp.headers["Location"]
            == f"/api/v1/incident-reports/{created_incident_id}/notes/{note_id}"
        )

        # 5. Transition to dismissed -> stamps dismissed_at
        dismiss_resp = client.patch(
            f"/api/v1/incident-reports/{created_incident_id}",
            headers=disp_headers,
            json={"status": "dismissed"},
        )
        assert dismiss_resp.status_code == 200
        assert dismiss_resp.json()["status"] == "dismissed"
        assert dismiss_resp.json()["dismissed_at"] is not None

        # 6. Dispatcher cannot delete (403); Admin can delete (204)
        assert (
            client.delete(
                f"/api/v1/incident-reports/{created_incident_id}", headers=disp_headers
            ).status_code
            == 403
        )
        assert (
            client.delete(
                f"/api/v1/incident-reports/{created_incident_id}", headers=admin_headers
            ).status_code
            == 204
        )
        created_incident_id = None
    finally:
        if created_incident_id is not None:
            client.delete(
                f"/api/v1/incident-reports/{created_incident_id}", headers=admin_headers
            )
        if created_msg_id is not None:
            with get_session_factory()() as db:
                msg = db.get(Message, uuid.UUID(created_msg_id))
                if msg is not None:
                    db.delete(msg)
                    db.commit()


def test_reassign_busy_label_and_closed_incident_guard() -> None:
    cfg = get_settings()
    client = _client()
    admin_headers = _auth_headers(client, cfg.seed_admin_username, cfg.seed_admin_password)
    disp_headers = _auth_headers(
        client, cfg.seed_dispatcher_username, cfg.seed_dispatcher_password
    )
    fire_resp = client.get("/api/v1/incident-types?q=Fire", headers=disp_headers)
    fire_id = next(t["id"] for t in fire_resp.json()["data"] if t["name"] == "Fire")

    def _create_incident() -> dict[str, object]:
        resp = client.post(
            "/api/v1/incident-reports",
            headers=disp_headers,
            json={
                "incident_type_id": fire_id,
                "lat": 7.9186,
                "lng": 125.3286,
                "details": "Reassign / busy-label test incident",
            },
        )
        assert resp.status_code == 201, resp.text
        return resp.json()

    def _nearest(incident_id: str) -> dict[str, dict[str, object]]:
        resp = client.get(
            f"/api/v1/incident-reports/{incident_id}/nearest-responders?limit=20",
            headers=disp_headers,
        )
        assert resp.status_code == 200
        return {item["call_sign"]: item for item in resp.json()["data"]}

    def _dispatch(incident_id: str, responder_id: str) -> object:
        # `send_aprs_dispatch=False` = voice-radio-only dispatch, so no rf-gateway is needed.
        return client.post(
            f"/api/v1/incident-reports/{incident_id}/dispatch",
            headers=disp_headers,
            json={"assigned_responder_id": responder_id, "send_aprs_dispatch": False},
        )

    incident_a = _create_incident()
    incident_b = _create_incident()
    ids = [str(incident_a["id"]), str(incident_b["id"])]
    try:
        units = _nearest(ids[0])
        assert "FIRE-01" in units
        other_call_sign = next(cs for cs in units if cs != "FIRE-01")

        # Dispatch FIRE-01 to A -> `dispatched` immediately (no ACK needed).
        first = _dispatch(ids[0], str(units["FIRE-01"]["responder_id"]))
        assert first.status_code == 200
        assert first.json()["incident"]["status"] == "dispatched"

        # FIRE-01 is busy on A but still selectable for B (dispatcher decides).
        on_b = _nearest(ids[1])
        assert on_b["FIRE-01"]["busy_report_code"] == incident_a["report_code"]

        # Reassign A -> another unit: timeline records the hand-over, busy label moves.
        reassigned = _dispatch(ids[0], str(units[other_call_sign]["responder_id"]))
        assert reassigned.status_code == 200
        body = reassigned.json()["incident"]
        assert body["status"] == "dispatched"
        assert body["assigned_responder_call_sign"] == other_call_sign
        assert any(
            f"Reassigned FIRE-01 → {other_call_sign}" in n["note"] for n in body["notes"]
        )
        after = _nearest(ids[1])
        assert after["FIRE-01"]["busy_report_code"] != incident_a["report_code"]
        assert after[other_call_sign]["busy_report_code"] == incident_a["report_code"]

        # Closed incidents cannot be (re)dispatched.
        dismissed = client.patch(
            f"/api/v1/incident-reports/{ids[0]}",
            headers=disp_headers,
            json={"status": "dismissed"},
        )
        assert dismissed.status_code == 200
        blocked = _dispatch(ids[0], str(units["FIRE-01"]["responder_id"]))
        assert blocked.status_code == 422
    finally:
        for incident_id in ids:
            client.delete(f"/api/v1/incident-reports/{incident_id}", headers=admin_headers)


def test_dashboard_summary_metrics(monkeypatch: pytest.MonkeyPatch) -> None:
    cfg = get_settings()
    client = _client()
    disp_headers = _auth_headers(
        client, cfg.seed_dispatcher_username, cfg.seed_dispatcher_password
    )

    monkeypatch.setattr(dashboard_module, "check_rf_gateway", lambda _url: "offline")
    resp = client.get("/api/v1/dashboard/summary", headers=disp_headers)
    assert resp.status_code == 200
    body = resp.json()

    assert body["total_incidents"] >= 15
    assert body["registered_responders"] >= 5
    assert body["rf_gateway_status"] == "offline"
    assert len(body["by_status"]) == 4  # open / dispatched / resolved / dismissed
    assert len(body["timeline_daily"]) == 14
    assert len(body["recent_incidents"]) == 5
    assert any(item["name"] == "Halapitan" for item in body["by_barangay"])
