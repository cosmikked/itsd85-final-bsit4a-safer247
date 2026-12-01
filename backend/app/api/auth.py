"""Authentication endpoints (`/api/v1/auth/*`): login, refresh, current user (B3, Q4)."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Annotated

from fastapi import APIRouter, Depends, Request
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.core.config import get_settings
from app.core.errors import ApiError
from app.core.rate_limit import login_rate_limiter
from app.core.security import (
    create_access_token,
    create_refresh_token,
    decode_token,
    require_auth,
    verify_password,
)
from app.db.models import User
from app.db.session import get_db

router = APIRouter(prefix="/api/v1/auth", tags=["Auth"])


class LoginRequest(BaseModel):
    """Credentials payload for `/api/v1/auth/login`."""

    username: str = Field(min_length=1, max_length=64)
    password: str = Field(min_length=1, max_length=256)


class RefreshRequest(BaseModel):
    """Refresh token payload for `/api/v1/auth/refresh`."""

    refresh_token: str = Field(min_length=1)


class AuthUserOut(BaseModel):
    """Public user summary returned in auth responses (never exposes `password_hash`)."""

    model_config = ConfigDict(from_attributes=True)

    id: uuid.UUID
    username: str
    full_name: str
    role: str
    is_active: bool
    created_at: datetime


class TokenResponse(BaseModel):
    """JWT access + refresh token bundle."""

    access_token: str
    refresh_token: str
    token_type: str = "bearer"
    expires_in: int
    user: AuthUserOut


def _build_token_response(user: User) -> TokenResponse:
    settings = get_settings()
    return TokenResponse(
        access_token=create_access_token(user.id, user.role, settings=settings),
        refresh_token=create_refresh_token(user.id, user.role, settings=settings),
        token_type="bearer",
        expires_in=settings.jwt_access_token_expire_minutes * 60,
        user=AuthUserOut.model_validate(user),
    )


@router.post("/login", response_model=TokenResponse)
def login(
    payload: LoginRequest,
    request: Request,
    db: Annotated[Session, Depends(get_db)],
) -> TokenResponse:
    """Authenticate username + password (Argon2) with rate limiting (`429`)."""
    settings = get_settings()
    username_clean = payload.username.strip()
    client_ip = request.client.host if request.client else "unknown"
    # Rate-limit per (IP, username) so brute-force attempts on one account don't lock others.
    rate_key = f"{client_ip}:{username_clean.lower()}"

    login_rate_limiter.check_allowed(
        rate_key,
        max_attempts=settings.login_rate_limit_max_attempts,
        window_seconds=settings.login_rate_limit_window_seconds,
    )

    user = db.scalar(select(User).where(func.lower(User.username) == username_clean.lower()))
    # Return the same generic 401 message for missing, inactive, or wrong-password checks
    # so attackers cannot probe which usernames exist.
    if user is None or not user.is_active or not verify_password(
        payload.password, user.password_hash
    ):
        login_rate_limiter.record_failure(
            rate_key, window_seconds=settings.login_rate_limit_window_seconds
        )
        raise ApiError(401, "UNAUTHORIZED", "Invalid username or password.")

    # Clear failure counter after valid login and stamp user_id for structured request logs.
    login_rate_limiter.reset(rate_key)
    request.state.user_id = str(user.id)
    return _build_token_response(user)


@router.post("/refresh", response_model=TokenResponse)
def refresh_tokens(
    payload: RefreshRequest,
    request: Request,
    db: Annotated[Session, Depends(get_db)],
) -> TokenResponse:
    """Exchange a valid refresh JWT for a fresh access + refresh token pair."""
    # `expected_type="refresh"` blocks normal 1h access tokens from being abused to refresh.
    claims = decode_token(payload.refresh_token, expected_type="refresh")
    try:
        user_id = uuid.UUID(str(claims["sub"]))
    except ValueError as exc:
        raise ApiError(401, "UNAUTHORIZED", "Invalid refresh token subject.") from exc

    # Re-check DB so deactivated/deleted users cannot mint new tokens with an old refresh JWT.
    user = db.get(User, user_id)
    if user is None or not user.is_active:
        raise ApiError(401, "UNAUTHORIZED", "User account is inactive or no longer exists.")

    request.state.user_id = str(user.id)
    return _build_token_response(user)


@router.get("/me", response_model=AuthUserOut)
def get_current_user_profile(
    current_user: Annotated[User, Depends(require_auth)],
) -> AuthUserOut:
    """Return the currently authenticated user's profile."""
    return AuthUserOut.model_validate(current_user)
