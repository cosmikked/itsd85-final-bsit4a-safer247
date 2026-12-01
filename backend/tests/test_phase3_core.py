"""Phase 3 (Increment 3.1) unit tests: core auth, RBAC, errors, rate limit, pagination, health."""

from __future__ import annotations

import uuid
from types import SimpleNamespace
from typing import Annotated

import pytest
from fastapi import Depends
from fastapi.testclient import TestClient
from pydantic import BaseModel
from sqlalchemy import Column, MetaData, Table, Text

from app.api import health as health_module
from app.core.config import Settings, get_settings
from app.core.errors import ApiError
from app.core.logging import redact_sensitive
from app.core.pagination import build_list_response, get_list_params, resolve_sort_column
from app.core.rate_limit import LoginRateLimiter
from app.core.security import (
    create_access_token,
    create_refresh_token,
    decode_token,
    hash_password,
    require_admin,
    require_auth,
    verify_password,
)
from app.db.models import User
from app.db.session import get_db
from app.main import create_app

TEST_JWT_SECRET = "test-only-safer247-jwt-secret-key-at-least-32-chars"


class _SampleBody(BaseModel):
    username: str
    age: int


@pytest.fixture(autouse=True)
def _isolated_settings(monkeypatch: pytest.MonkeyPatch):
    monkeypatch.setenv("JWT_SECRET_KEY", TEST_JWT_SECRET)
    monkeypatch.setenv("APP_VERSION", "test-sha")
    get_settings.cache_clear()
    yield
    get_settings.cache_clear()


def test_argon2_password_hashing_and_verification() -> None:
    hashed = hash_password("ResponderPass2026!")
    assert hashed.startswith("$argon2")
    assert verify_password("ResponderPass2026!", hashed) is True
    assert verify_password("WrongPassword", hashed) is False
    assert verify_password("anything", "not-a-valid-argon2-hash") is False


def test_jwt_access_and_refresh_roundtrip_and_rejection() -> None:
    uid = uuid.uuid4()
    cfg = Settings(jwt_secret_key=TEST_JWT_SECRET)

    access = create_access_token(uid, "admin", settings=cfg)
    refresh = create_refresh_token(uid, "admin", settings=cfg)

    decoded_access = decode_token(access, expected_type="access", settings=cfg)
    assert decoded_access["sub"] == str(uid)
    assert decoded_access["role"] == "admin"
    assert decoded_access["type"] == "access"

    decoded_refresh = decode_token(refresh, expected_type="refresh", settings=cfg)
    assert decoded_refresh["type"] == "refresh"

    # Using a refresh token where an access token is expected must fail with 401.
    with pytest.raises(ApiError) as exc_wrong_type:
        decode_token(refresh, expected_type="access", settings=cfg)
    assert exc_wrong_type.value.status_code == 401

    # Tampered signature must fail with 401.
    with pytest.raises(ApiError) as exc_bad_sig:
        decode_token(access + "tampered", expected_type="access", settings=cfg)
    assert exc_bad_sig.value.status_code == 401

    # Short or missing JWT secret must raise RuntimeError.
    with pytest.raises(RuntimeError, match="JWT_SECRET_KEY"):
        Settings(jwt_secret_key="short").require_jwt_secret_key()


def test_login_rate_limiter_enforces_429_and_resets() -> None:
    limiter = LoginRateLimiter()
    key = "127.0.0.1:admin"

    for _ in range(3):
        limiter.check_allowed(key, max_attempts=3, window_seconds=60)
        limiter.record_failure(key, window_seconds=60)

    with pytest.raises(ApiError) as exc:
        limiter.check_allowed(key, max_attempts=3, window_seconds=60)
    assert exc.value.status_code == 429
    assert exc.value.code == "TOO_MANY_REQUESTS"
    assert exc.value.headers is not None
    assert int(exc.value.headers["Retry-After"]) >= 1

    limiter.reset(key)
    limiter.check_allowed(key, max_attempts=3, window_seconds=60)


def test_unified_error_handlers_and_rbac_guards() -> None:
    test_app = create_app()

    @test_app.post("/_test/validate")
    def _validate(body: _SampleBody) -> dict[str, str]:
        return {"username": body.username}

    @test_app.get("/_test/boom")
    def _boom() -> None:
        raise RuntimeError("secret-db-password-must-never-leak")

    @test_app.get("/_test/admin-only")
    def _admin_only(user: Annotated[User, Depends(require_admin)]) -> dict[str, str]:
        return {"role": user.role}

    @test_app.get("/_test/auth-only")
    def _auth_only(user: Annotated[User, Depends(require_auth)]) -> dict[str, str]:
        return {"username": user.username}

    admin_id = uuid.uuid4()
    dispatcher_id = uuid.uuid4()
    users_by_id = {
        admin_id: SimpleNamespace(
            id=admin_id, username="admin", role="admin", is_active=True
        ),
        dispatcher_id: SimpleNamespace(
            id=dispatcher_id, username="dispatcher", role="dispatcher", is_active=True
        ),
    }

    class _FakeDb:
        def get(self, _model: object, uid: uuid.UUID) -> object:
            return users_by_id.get(uid)

    test_app.dependency_overrides[get_db] = lambda: _FakeDb()

    client = TestClient(test_app, raise_server_exceptions=False)

    # 404 unknown route
    r404 = client.get("/api/v1/does-not-exist")
    assert r404.status_code == 404
    assert r404.json()["error"]["code"] == "NOT_FOUND"
    assert "X-Request-ID" in r404.headers

    # 422 validation error
    r422 = client.post("/_test/validate", json={"username": "ok", "age": "bad-int"})
    assert r422.status_code == 422
    err422 = r422.json()["error"]
    assert err422["code"] == "VALIDATION_ERROR"
    assert err422["details"][0]["field"] == "age"

    # 500 unhandled exception leaks zero internal text
    r500 = client.get("/_test/boom")
    assert r500.status_code == 500
    assert r500.json() == {
        "error": {
            "code": "INTERNAL_SERVER_ERROR",
            "message": "An unexpected internal error occurred.",
            "details": [],
        }
    }
    assert "secret-db-password" not in r500.text

    # RBAC checks: 401 unauthenticated, 403 dispatcher on admin route, 200 admin
    assert client.get("/_test/auth-only").status_code == 401

    disp_token = create_access_token(dispatcher_id, "dispatcher")
    r403 = client.get("/_test/admin-only", headers={"Authorization": f"Bearer {disp_token}"})
    assert r403.status_code == 403
    assert r403.json()["error"]["code"] == "FORBIDDEN"

    admin_token = create_access_token(admin_id, "admin")
    r200 = client.get("/_test/admin-only", headers={"Authorization": f"Bearer {admin_token}"})
    assert r200.status_code == 200
    assert r200.json() == {"role": "admin"}


def test_sensitive_log_redaction() -> None:
    raw = {
        "Authorization": "Bearer secret-jwt",
        "nested": {"password": "123", "refresh_token": "rt", "safe": "ok"},
        "items": [{"access_token": "at"}],
    }
    redacted = redact_sensitive(raw)
    assert redacted["Authorization"] == "[REDACTED]"
    assert redacted["nested"]["password"] == "[REDACTED]"
    assert redacted["nested"]["refresh_token"] == "[REDACTED]"
    assert redacted["nested"]["safe"] == "ok"
    assert redacted["items"][0]["access_token"] == "[REDACTED]"


def test_pagination_and_sort_resolution() -> None:
    params = get_list_params(page=2, limit=10, sort="-name", q="  halapitan  ")
    assert params.offset == 10
    assert params.q == "halapitan"

    envelope = build_list_response(data=[{"id": 1}], total=21, page=2, limit=10)
    assert envelope == {
        "data": [{"id": 1}],
        "meta": {"page": 2, "limit": 10, "total": 21, "total_pages": 3},
    }

    table = Table("sample", MetaData(), Column("name", Text))
    allowed = {"name": table.c.name}
    assert "DESC" in str(resolve_sort_column("-name", allowed, table.c.name.asc()))
    assert "ASC" in str(resolve_sort_column("name", allowed, table.c.name.desc()))

    with pytest.raises(ApiError) as exc:
        resolve_sort_column("invalid_col", allowed, table.c.name.asc())
    assert exc.value.status_code == 422


def test_health_and_openapi_docs_endpoints(monkeypatch: pytest.MonkeyPatch) -> None:
    client = TestClient(create_app())

    # 1. Both connected -> 200 ok
    monkeypatch.setattr(health_module, "check_database", lambda: "connected")
    monkeypatch.setattr(health_module, "check_rf_gateway", lambda _url: "connected")
    resp_ok = client.get("/api/health")
    assert resp_ok.status_code == 200
    assert resp_ok.json() == {
        "status": "ok",
        "version": "test-sha",
        "database": "connected",
        "rf_gateway": "connected",
    }

    # 2. rf-gateway offline -> 200 degraded (T3 graceful fallback)
    monkeypatch.setattr(health_module, "check_rf_gateway", lambda _url: "offline")
    resp_deg = client.get("/api/health")
    assert resp_deg.status_code == 200
    assert resp_deg.json()["status"] == "degraded"
    assert resp_deg.json()["rf_gateway"] == "offline"

    # 3. Database disconnected -> 503 unhealthy
    monkeypatch.setattr(health_module, "check_database", lambda: "disconnected")
    resp_unhealthy = client.get("/api/health")
    assert resp_unhealthy.status_code == 503
    assert resp_unhealthy.json()["status"] == "unhealthy"

    # 4. Swagger UI & OpenAPI 3 JSON
    assert client.get("/api/docs").status_code == 200
    openapi_resp = client.get("/api/openapi.json")
    assert openapi_resp.status_code == 200
    assert "/api/health" in openapi_resp.json()["paths"]
