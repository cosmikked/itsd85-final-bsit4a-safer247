"""Argon2 password hashing, JWT Bearer auth, and RBAC dependencies (B3, B4, Q4)."""

from __future__ import annotations

import uuid
from datetime import UTC, datetime, timedelta
from typing import Annotated, Any, Literal

import jwt
from argon2 import PasswordHasher
from argon2.exceptions import InvalidHashError, VerificationError, VerifyMismatchError
from fastapi import Depends, Request
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from jwt import PyJWTError
from sqlalchemy.orm import Session

from app.core.config import Settings, get_settings
from app.core.errors import ApiError
from app.db.models import User
from app.db.session import get_db

_PASSWORD_HASHER = PasswordHasher()
_BEARER_SCHEME = HTTPBearer(auto_error=False)
_JWT_ALGORITHM = "HS256"


def hash_password(plain: str) -> str:
    """Hash a plaintext password using Argon2id."""
    return _PASSWORD_HASHER.hash(plain)


def verify_password(plain: str, password_hash: str) -> bool:
    """Verify a plaintext password against an Argon2id hash without raising."""
    try:
        return _PASSWORD_HASHER.verify(password_hash, plain)
    except (VerifyMismatchError, InvalidHashError, VerificationError):
        return False


def _create_token(
    user_id: uuid.UUID,
    role: str,
    token_type: Literal["access", "refresh"],
    expires_delta: timedelta,
    settings: Settings | None = None,
) -> str:
    cfg = settings or get_settings()
    secret = cfg.require_jwt_secret_key()
    now = datetime.now(UTC)
    payload = {
        "sub": str(user_id),
        "role": role,
        "type": token_type,
        "iat": now,
        "exp": now + expires_delta,
    }
    return jwt.encode(payload, secret, algorithm=_JWT_ALGORITHM)


def create_access_token(
    user_id: uuid.UUID,
    role: str,
    settings: Settings | None = None,
) -> str:
    """Create a short-lived JWT access token (default 1 hour)."""
    cfg = settings or get_settings()
    return _create_token(
        user_id=user_id,
        role=role,
        token_type="access",
        expires_delta=timedelta(minutes=cfg.jwt_access_token_expire_minutes),
        settings=cfg,
    )


def create_refresh_token(
    user_id: uuid.UUID,
    role: str,
    settings: Settings | None = None,
) -> str:
    """Create a longer-lived JWT refresh token (default 7 days)."""
    cfg = settings or get_settings()
    return _create_token(
        user_id=user_id,
        role=role,
        token_type="refresh",
        expires_delta=timedelta(days=cfg.jwt_refresh_token_expire_days),
        settings=cfg,
    )


def decode_token(
    token: str,
    expected_type: Literal["access", "refresh"],
    settings: Settings | None = None,
) -> dict[str, Any]:
    """Validate JWT signature, expiration, subject, role, and expected token type."""
    cfg = settings or get_settings()
    secret = cfg.require_jwt_secret_key()
    auth_headers = {"WWW-Authenticate": "Bearer"}

    try:
        payload = jwt.decode(token, secret, algorithms=[_JWT_ALGORITHM])
    except PyJWTError as exc:
        raise ApiError(
            401,
            "UNAUTHORIZED",
            "Invalid or expired authentication token.",
            headers=auth_headers,
        ) from exc

    if payload.get("type") != expected_type or not payload.get("sub") or not payload.get("role"):
        raise ApiError(
            401,
            "UNAUTHORIZED",
            "Invalid authentication token claims.",
            headers=auth_headers,
        )
    return payload


def require_auth(
    request: Request,
    credentials: Annotated[HTTPAuthorizationCredentials | None, Depends(_BEARER_SCHEME)],
    db: Annotated[Session, Depends(get_db)],
) -> User:
    """Authenticate an active web user from a Bearer JWT access token."""
    auth_headers = {"WWW-Authenticate": "Bearer"}
    if credentials is None or credentials.scheme.lower() != "bearer":
        raise ApiError(
            401,
            "UNAUTHORIZED",
            "Authentication credentials were not provided.",
            headers=auth_headers,
        )

    payload = decode_token(credentials.credentials, expected_type="access")
    try:
        user_id = uuid.UUID(str(payload["sub"]))
    except ValueError as exc:
        raise ApiError(
            401,
            "UNAUTHORIZED",
            "Invalid authentication token subject.",
            headers=auth_headers,
        ) from exc

    user = db.get(User, user_id)
    if user is None or not user.is_active:
        raise ApiError(
            401,
            "UNAUTHORIZED",
            "User account is inactive or no longer exists.",
            headers=auth_headers,
        )

    request.state.user_id = str(user.id)
    return user


def require_admin(current_user: Annotated[User, Depends(require_auth)]) -> User:
    """Enforce `admin` role server-side (`403 Forbidden` for `dispatcher`)."""
    if current_user.role != "admin":
        raise ApiError(403, "FORBIDDEN", "Administrator privileges required.")
    return current_user
