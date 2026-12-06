"""Phase 3 (Increment 3.2) integration tests: Auth, Users, Barangays, Incident Types, Settings."""

from __future__ import annotations

from collections.abc import Iterator

import pytest
from fastapi.testclient import TestClient

from app.core.config import get_settings
from app.core.rate_limit import login_rate_limiter
from app.db.session import reset_db_caches
from app.main import create_app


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
    assert (
        client.patch("/api/v1/barangays/1", headers=headers, json={"area_km2": 1.0}).status_code
        == 403
    )

    # Read-only reference endpoints are allowed; the catalog QR endpoint no longer exists
    assert client.get("/api/v1/barangays", headers=headers).status_code == 200
    assert client.get("/api/v1/incident-types", headers=headers).status_code == 200
    assert client.get("/api/v1/settings/catalog-qr", headers=headers).status_code == 404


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


def test_incident_types_crud_and_protected_defaults() -> None:
    cfg = get_settings()
    client = _client()
    admin = _login(client, cfg.seed_admin_username, cfg.seed_admin_password)
    headers = {"Authorization": f"Bearer {admin['access_token']}"}

    # Baseline Fire type must be protected from deletion; `is_active` is no longer editable
    types_resp = client.get("/api/v1/incident-types?limit=50", headers=headers)
    assert types_resp.status_code == 200
    fire = next(t for t in types_resp.json()["data"] if t["name"] == "Fire")
    assert fire["is_system"] is True
    # Every type reports how many incident reports use it (zero or more, never missing).
    counts = [t["incident_count"] for t in types_resp.json()["data"]]
    assert all(isinstance(c, int) and c >= 0 for c in counts)
    fire_detail = client.get(f"/api/v1/incident-types/{fire['id']}", headers=headers).json()
    assert fire_detail["incident_count"] == fire["incident_count"]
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
        assert created["incident_count"] == 0

        # Immutable `name` rejected with 422
        assert (
            client.patch(
                f"/api/v1/incident-types/{created_type_id}",
                headers=headers,
                json={"name": "Tremor"},
            ).status_code
            == 422
        )

        # Settings no longer expose any catalog version
        settings_body = client.get("/api/v1/settings", headers=headers).json()
        assert "catalog_version" not in settings_body
        assert "beacon_interval_sec" not in settings_body
        assert settings_body["rf_network_source"] == "S247"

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


def test_barangay_admin_can_only_edit_name_and_area() -> None:
    cfg = get_settings()
    client = _client()
    admin = _login(client, cfg.seed_admin_username, cfg.seed_admin_password)
    headers = {"Authorization": f"Bearer {admin['access_token']}"}

    listing = client.get("/api/v1/barangays?q=Halapitan", headers=headers).json()["data"]
    halapitan = next(b for b in listing if b["name"] == "Halapitan")
    url = f"/api/v1/barangays/{halapitan['id']}"
    original_area = halapitan["area_km2"]

    try:
        # Area correction works and returns the full record (boundary untouched)
        patched = client.patch(url, headers=headers, json={"area_km2": 12.34})
        assert patched.status_code == 200
        assert patched.json()["area_km2"] == 12.34
        assert patched.json()["geometry"]["type"] in ("Polygon", "MultiPolygon")

        # Name clash with another seeded barangay -> 409
        clash = client.patch(url, headers=headers, json={"name": "Namnam"})
        assert clash.status_code == 409

        # Polygon and PSGC code are fixed reference data -> 422
        polygon_edit = {"geometry": {"type": "Polygon", "coordinates": []}}
        for forbidden in (polygon_edit, {"psgc_code": "X"}):
            assert client.patch(url, headers=headers, json=forbidden).status_code == 422

        # No create / delete endpoints any more -> 405 Method Not Allowed
        assert client.post("/api/v1/barangays", headers=headers, json={}).status_code == 405
        assert client.delete(url, headers=headers).status_code == 405
    finally:
        # Restore the seeded area so repeated runs stay clean
        client.patch(url, headers=headers, json={"area_km2": original_area or 1.0})
