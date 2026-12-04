"""Phase 3 (Increment 3.3) integration tests: Responders, Onboarding QR, and Templates."""

from __future__ import annotations

import json
from collections.abc import Iterator

import pytest
from fastapi.testclient import TestClient

from app.core.config import get_settings
from app.core.rate_limit import login_rate_limiter
from app.db.session import reset_db_caches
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


def test_responders_crud_onboarding_qr_and_rbac() -> None:
    cfg = get_settings()
    client = _client()
    admin_headers = _auth_headers(client, cfg.seed_admin_username, cfg.seed_admin_password)
    disp_headers = _auth_headers(
        client, cfg.seed_dispatcher_username, cfg.seed_dispatcher_password
    )

    # Fetch Halapitan barangay ID for assignment
    bg_resp = client.get("/api/v1/barangays?q=Halapitan", headers=admin_headers)
    assert bg_resp.status_code == 200
    halapitan_id = next(b["id"] for b in bg_resp.json()["data"] if b["name"] == "Halapitan")

    # Dispatcher has read-only access on responders and 403 on writes/QR
    list_resp = client.get("/api/v1/responders", headers=disp_headers)
    assert list_resp.status_code == 200
    assert list_resp.json()["meta"]["total"] >= 5
    first_id = list_resp.json()["data"][0]["id"]

    assert (
        client.post(
            "/api/v1/responders",
            headers=disp_headers,
            json={"call_sign": "UNIT-98"},
        ).status_code
        == 403
    )
    assert (
        client.patch(
            f"/api/v1/responders/{first_id}",
            headers=disp_headers,
            json={"is_active": False},
        ).status_code
        == 403
    )
    assert (
        client.get(f"/api/v1/responders/{first_id}/onboarding-qr", headers=disp_headers).status_code
        == 403
    )
    assert client.delete(f"/api/v1/responders/{first_id}", headers=disp_headers).status_code == 403

    created_id: str | None = None
    try:
        # Admin creates responder with lowercase/padded call sign -> normalized UPPERCASE trimmed
        create_resp = client.post(
            "/api/v1/responders",
            headers=admin_headers,
            json={
                "call_sign": "  unit-99 ",
                "display_name": "Temp Unit 99",
                "team_type": "Rescue",
                "assigned_barangay_id": halapitan_id,
            },
        )
        assert create_resp.status_code == 201
        created = create_resp.json()
        created_id = created["id"]
        assert create_resp.headers["Location"] == f"/api/v1/responders/{created_id}"
        assert created["call_sign"] == "UNIT-99"
        assert created["assigned_barangay_name"] == "Halapitan"

        # Duplicate call sign -> 409 Conflict
        dup = client.post(
            "/api/v1/responders",
            headers=admin_headers,
            json={"call_sign": "unit-99"},
        )
        assert dup.status_code == 409

        # Attempting to mutate immutable `call_sign` via PATCH -> 422
        assert (
            client.patch(
                f"/api/v1/responders/{created_id}",
                headers=admin_headers,
                json={"call_sign": "UNIT-100"},
            ).status_code
            == 422
        )

        # Personal Onboarding QR (`S247:1`, `t: onboard`)
        qr_resp = client.get(
            f"/api/v1/responders/{created_id}/onboarding-qr",
            headers=admin_headers,
        )
        assert qr_resp.status_code == 200
        qr_text = qr_resp.json()["qr_text"]
        assert qr_text.startswith("S247:1:")
        qr_obj = json.loads(qr_text[len("S247:1:") :])
        assert qr_obj["t"] == "onboard"
        assert qr_obj["r"]["cs"] == "UNIT-99"
        # Identity-only QR: no barangay, radio block, incident types, or version
        assert set(qr_obj) == {"t", "r"}
        assert set(qr_obj["r"]) == {"cs", "dn", "tm"}

        # Delete responder -> 204
        assert (
            client.delete(f"/api/v1/responders/{created_id}", headers=admin_headers).status_code
            == 204
        )
        created_id = None
    finally:
        if created_id is not None:
            client.delete(f"/api/v1/responders/{created_id}", headers=admin_headers)


def test_responders_tracking_and_location_history() -> None:
    cfg = get_settings()
    client = _client()
    disp_headers = _auth_headers(
        client, cfg.seed_dispatcher_username, cfg.seed_dispatcher_password
    )

    tracking_resp = client.get("/api/v1/responders/tracking", headers=disp_headers)
    assert tracking_resp.status_code == 200
    items = tracking_resp.json()["data"]
    assert len(items) >= 5

    fire_01 = next(item for item in items if item["call_sign"] == "FIRE-01")
    assert fire_01["latest_location"] is not None
    assert len(fire_01["trail"]) == 3
    assert fire_01["trail"][0]["recorded_at"] <= fire_01["trail"][-1]["recorded_at"]

    loc_resp = client.get(
        f"/api/v1/responders/{fire_01['id']}/locations",
        headers=disp_headers,
    )
    assert loc_resp.status_code == 200
    assert loc_resp.json()["meta"]["total"] == 3


def test_advisory_templates_crud_validation_and_rbac() -> None:
    cfg = get_settings()
    client = _client()
    admin_headers = _auth_headers(client, cfg.seed_admin_username, cfg.seed_admin_password)
    disp_headers = _auth_headers(
        client, cfg.seed_dispatcher_username, cfg.seed_dispatcher_password
    )

    # Dispatcher can list and create templates
    list_resp = client.get("/api/v1/advisory-templates", headers=disp_headers)
    assert list_resp.status_code == 200
    assert list_resp.json()["meta"]["total"] >= 4

    # > 175 chars or newline body rejected with 422
    assert (
        client.post(
            "/api/v1/advisory-templates",
            headers=disp_headers,
            json={"title": "Too Long", "category": "General", "body": "A" * 176},
        ).status_code
        == 422
    )
    assert (
        client.post(
            "/api/v1/advisory-templates",
            headers=disp_headers,
            json={"title": "Multiline", "category": "General", "body": "Line 1\nLine 2"},
        ).status_code
        == 422
    )

    created_id: str | None = None
    try:
        create_resp = client.post(
            "/api/v1/advisory-templates",
            headers=disp_headers,
            json={
                "title": "Temp Test Advisory",
                "category": "Weather",
                "body": "Prepare flood kits and keep radios charged.",
            },
        )
        assert create_resp.status_code == 201
        created_id = create_resp.json()["id"]
        assert create_resp.headers["Location"] == f"/api/v1/advisory-templates/{created_id}"

        # Duplicate title -> 409 Conflict
        assert (
            client.post(
                "/api/v1/advisory-templates",
                headers=disp_headers,
                json={
                    "title": "temp test advisory",
                    "category": "Weather",
                    "body": "Duplicate check.",
                },
            ).status_code
            == 409
        )

        # Dispatcher can PATCH
        patch_resp = client.patch(
            f"/api/v1/advisory-templates/{created_id}",
            headers=disp_headers,
            json={"body": "Updated flood kit advisory."},
        )
        assert patch_resp.status_code == 200
        assert patch_resp.json()["body"] == "Updated flood kit advisory."

        # Dispatcher CANNOT DELETE (403); Admin CAN DELETE (204)
        assert (
            client.delete(
                f"/api/v1/advisory-templates/{created_id}", headers=disp_headers
            ).status_code
            == 403
        )
        assert (
            client.delete(
                f"/api/v1/advisory-templates/{created_id}", headers=admin_headers
            ).status_code
            == 204
        )
        created_id = None
    finally:
        if created_id is not None:
            client.delete(f"/api/v1/advisory-templates/{created_id}", headers=admin_headers)
