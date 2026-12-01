"""Phase 3 (Increment 3.2) integration tests: Auth, Users, Barangays, Incident Types, Settings."""

from __future__ import annotations

import json
from collections.abc import Iterator

import pytest
from fastapi.testclient import TestClient

from app.core.config import get_settings
from app.core.rate_limit import login_rate_limiter
from app.db.session import get_session_factory, reset_db_caches
from app.main import create_app
from app.services.qr_catalog import upsert_setting


@pytest.fixture(autouse=True)
def _reset_rate_limiter_and_settings() -> Iterator[None]:
    get_settings.cache_clear()
    reset_db_caches()
    login_rate_limiter.clear_all()
    yield
    login_rate_limiter.clear_all()
    get_settings.cache_clear()
    reset_db_caches()


def _client() -> TestClient:
    return TestClient(create_app())


def _login(client: TestClient, username: str, password: str) -> dict:
    resp = client.post(
        "/api/v1/auth/login",
        json={"username": username, "password": password},
    )
    assert resp.status_code == 200, resp.text
    return resp.json()


def test_auth_login_refresh_me_and_rate_limit() -> None:
    cfg = get_settings()
    client = _client()

    # 1. Valid admin login
    tokens = _login(client, cfg.seed_admin_username, cfg.seed_admin_password)
    assert tokens["token_type"] == "bearer"
    assert tokens["user"]["role"] == "admin"

    # 2. /me returns current user
    me_resp = client.get(
        "/api/v1/auth/me",
        headers={"Authorization": f"Bearer {tokens['access_token']}"},
    )
    assert me_resp.status_code == 200
    assert me_resp.json()["username"] == cfg.seed_admin_username

    # 3. /refresh exchanges refresh_token cleanly
    refresh_resp = client.post(
        "/api/v1/auth/refresh",
        json={"refresh_token": tokens["refresh_token"]},
    )
    assert refresh_resp.status_code == 200
    assert refresh_resp.json()["user"]["username"] == cfg.seed_admin_username

    # 4. Repeated bad logins trigger 429 rate limiting
    for _ in range(cfg.login_rate_limit_max_attempts):
        bad = client.post(
            "/api/v1/auth/login",
            json={"username": "rate_limit_probe", "password": "wrong-password"},
        )
        assert bad.status_code == 401

    blocked = client.post(
        "/api/v1/auth/login",
        json={"username": "rate_limit_probe", "password": "wrong-password"},
    )
    assert blocked.status_code == 429
    assert blocked.json()["error"]["code"] == "TOO_MANY_REQUESTS"
    assert "Retry-After" in blocked.headers


def test_dispatcher_rbac_403_and_read_only_access() -> None:
    cfg = get_settings()
    client = _client()
    disp = _login(client, cfg.seed_dispatcher_username, cfg.seed_dispatcher_password)
    headers = {"Authorization": f"Bearer {disp['access_token']}"}

    # Admin-only endpoints must return 403 Forbidden for dispatcher
    assert client.get("/api/v1/users", headers=headers).status_code == 403
    assert (
        client.post(
            "/api/v1/incident-types",
            headers=headers,
            json={"name": "Tsunami", "color_hex": "#0284C7"},
        ).status_code
        == 403
    )
    assert (
        client.patch(
            "/api/v1/settings",
            headers=headers,
            json={"tx_delay_ms": 700},
        ).status_code
        == 403
    )
    assert client.delete("/api/v1/barangays/1", headers=headers).status_code == 403

    # Read-only reference endpoints + Shared Catalog QR are allowed
    assert client.get("/api/v1/barangays", headers=headers).status_code == 200
    assert client.get("/api/v1/incident-types", headers=headers).status_code == 200
    qr_resp = client.get("/api/v1/settings/catalog-qr", headers=headers)
    assert qr_resp.status_code == 200
    assert qr_resp.json()["qr_text"].startswith("S247:1:")


def test_users_crud_and_self_protection() -> None:
    cfg = get_settings()
    client = _client()
    admin = _login(client, cfg.seed_admin_username, cfg.seed_admin_password)
    headers = {"Authorization": f"Bearer {admin['access_token']}"}

    # Cannot delete own admin account
    self_del = client.delete(f"/api/v1/users/{admin['user']['id']}", headers=headers)
    assert self_del.status_code == 422

    created_id: str | None = None
    try:
        create_resp = client.post(
            "/api/v1/users",
            headers=headers,
            json={
                "username": "test_disp_temp",
                "full_name": "Temp Dispatcher",
                "password": "TempUserPass2026!",
                "role": "dispatcher",
            },
        )
        assert create_resp.status_code == 201
        created_id = create_resp.json()["id"]
        assert create_resp.headers["Location"] == f"/api/v1/users/{created_id}"

        # Duplicate username -> 409 Conflict
        dup = client.post(
            "/api/v1/users",
            headers=headers,
            json={
                "username": "TEST_DISP_TEMP",
                "full_name": "Duplicate",
                "password": "TempUserPass2026!",
                "role": "dispatcher",
            },
        )
        assert dup.status_code == 409

        # PATCH updates full_name
        patch_resp = client.patch(
            f"/api/v1/users/{created_id}",
            headers=headers,
            json={"full_name": "Updated Temp Dispatcher"},
        )
        assert patch_resp.status_code == 200
        assert patch_resp.json()["full_name"] == "Updated Temp Dispatcher"

        # DELETE -> 204
        del_resp = client.delete(f"/api/v1/users/{created_id}", headers=headers)
        assert del_resp.status_code == 204
        created_id = None
    finally:
        if created_id is not None:
            client.delete(f"/api/v1/users/{created_id}", headers=headers)


def test_dynamic_incident_types_and_catalog_qr() -> None:
    cfg = get_settings()
    client = _client()
    admin = _login(client, cfg.seed_admin_username, cfg.seed_admin_password)
    headers = {"Authorization": f"Bearer {admin['access_token']}"}

    # Snapshot initial catalog_version so we can restore cleanly after test
    initial_settings = client.get("/api/v1/settings", headers=headers).json()
    initial_version = initial_settings["catalog_version"]

    # Baseline Fire type must be protected from deactivation and deletion
    types_resp = client.get("/api/v1/incident-types?limit=50", headers=headers)
    assert types_resp.status_code == 200
    fire = next(t for t in types_resp.json()["data"] if t["name"] == "Fire")
    assert fire["is_system"] is True
    assert (
        client.patch(
            f"/api/v1/incident-types/{fire['id']}",
            headers=headers,
            json={"is_active": False},
        ).status_code
        == 422
    )
    assert client.delete(f"/api/v1/incident-types/{fire['id']}", headers=headers).status_code == 422

    # Legacy alias 'FRE' maps to 'Fire' and returns 409 Conflict
    assert (
        client.post(
            "/api/v1/incident-types",
            headers=headers,
            json={"name": "FRE", "color_hex": "#DC2626"},
        ).status_code
        == 409
    )

    created_type_id: int | None = None
    try:
        create_resp = client.post(
            "/api/v1/incident-types",
            headers=headers,
            json={
                "name": "Earthquake",
                "description": "Seismic tremor or structural collapse.",
                "color_hex": "#7c3aed",
            },
        )
        assert create_resp.status_code == 201
        created = create_resp.json()
        created_type_id = created["id"]
        assert create_resp.headers["Location"] == f"/api/v1/incident-types/{created_type_id}"
        assert created["color_hex"] == "#7C3AED"
        assert created["is_system"] is False

        # Immutable `name` rejected with 422
        assert (
            client.patch(
                f"/api/v1/incident-types/{created_type_id}",
                headers=headers,
                json={"name": "Tremor"},
            ).status_code
            == 422
        )

        # Catalog Sync QR reflects bumped version, fixed S247, and Earthquake entry
        qr_resp = client.get("/api/v1/settings/catalog-qr", headers=headers)
        assert qr_resp.status_code == 200
        qr_body = qr_resp.json()
        assert qr_body["catalog_version"] == initial_version + 1
        assert qr_body["qr_text"].startswith("S247:1:")
        parsed_qr = json.loads(qr_body["qr_text"][len("S247:1:") :])
        assert parsed_qr["t"] == "catalog"
        assert parsed_qr["rf"]["st"] == "S247"
        assert any(item["n"] == "Earthquake" and item["a"] == 1 for item in parsed_qr["it"])

        # Hard-delete unused custom type -> 204
        assert (
            client.delete(
                f"/api/v1/incident-types/{created_type_id}", headers=headers
            ).status_code
            == 204
        )
        created_type_id = None
    finally:
        if created_type_id is not None:
            client.delete(f"/api/v1/incident-types/{created_type_id}", headers=headers)
        with get_session_factory()() as db:
            upsert_setting(db, "catalog_version", initial_version)
            db.commit()


def test_barangays_list_and_halapitan_geometry() -> None:
    cfg = get_settings()
    client = _client()
    admin = _login(client, cfg.seed_admin_username, cfg.seed_admin_password)
    headers = {"Authorization": f"Bearer {admin['access_token']}"}

    resp = client.get(
        "/api/v1/barangays?limit=50&include_geometry=true&q=Halapitan",
        headers=headers,
    )
    assert resp.status_code == 200
    body = resp.json()
    assert body["meta"]["total"] >= 1
    halapitan = next(b for b in body["data"] if b["name"] == "Halapitan")
    assert halapitan["geometry"]["type"] in ("Polygon", "MultiPolygon")
    assert 7.0 < halapitan["centroid_lat"] < 9.0
    assert 124.0 < halapitan["centroid_lng"] < 126.0
