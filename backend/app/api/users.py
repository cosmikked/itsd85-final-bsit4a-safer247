"""Admin-only Web User & Role Management endpoints (`/api/v1/users/*`) (B2, B4)."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Annotated, Any, Literal

from fastapi import APIRouter, Depends, Query, Response
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import func, or_, select
from sqlalchemy.orm import Session

from app.core.errors import ApiError
from app.core.pagination import (
    ListParams,
    build_list_response,
    get_list_params,
    resolve_sort_column,
)
from app.core.security import hash_password, require_admin
from app.db.models import User
from app.db.session import get_db

router = APIRouter(prefix="/api/v1/users", tags=["Users"])


class UserOut(BaseModel):
    """Serialized web user account (excludes `password_hash`)."""

    model_config = ConfigDict(from_attributes=True)

    id: uuid.UUID
    username: str
    full_name: str
    role: str
    is_active: bool
    created_at: datetime
    updated_at: datetime


class UserListResponse(BaseModel):
    """Paginated user list envelope."""

    data: list[UserOut]
    meta: dict[str, int]


class UserCreateRequest(BaseModel):
    """Payload to create a new `admin` or `dispatcher` account."""

    username: str = Field(min_length=3, max_length=50)
    full_name: str = Field(min_length=1, max_length=120)
    password: str = Field(min_length=8, max_length=128)
    role: Literal["admin", "dispatcher"]
    is_active: bool = True


class UserUpdateRequest(BaseModel):
    """Partial update payload for an existing user account."""

    # `extra="forbid"` rejects unexpected fields (e.g. attempting to mutate `username`).
    model_config = ConfigDict(extra="forbid")

    full_name: str | None = Field(default=None, min_length=1, max_length=120)
    role: Literal["admin", "dispatcher"] | None = None
    is_active: bool | None = None
    password: str | None = Field(default=None, min_length=8, max_length=128)


@router.get("", response_model=UserListResponse)
def list_users(
    # `_admin` enforces server-side RBAC (`403` for dispatcher) even if unused in body.
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
    params: Annotated[ListParams, Depends(get_list_params)],
    role: Annotated[Literal["admin", "dispatcher"] | None, Query()] = None,
    is_active: Annotated[bool | None, Query()] = None,
) -> dict[str, Any]:
    """List web user accounts with pagination, filtering, search, and sorting."""
    filters = []
    if role is not None:
        filters.append(User.role == role)
    if is_active is not None:
        filters.append(User.is_active == is_active)
    if params.q:
        pattern = f"%{params.q}%"
        filters.append(or_(User.username.ilike(pattern), User.full_name.ilike(pattern)))

    count_stmt = select(func.count()).select_from(User).where(*filters)
    total = int(db.scalar(count_stmt) or 0)

    # Whitelist sortable columns so `?sort=` cannot reference arbitrary model attributes.
    order_expr = resolve_sort_column(
        params.sort,
        {
            "username": User.username,
            "full_name": User.full_name,
            "role": User.role,
            "created_at": User.created_at,
        },
        User.created_at.desc(),
    )
    rows = db.scalars(
        select(User).where(*filters).order_by(order_expr).offset(params.offset).limit(params.limit)
    ).all()
    data = [UserOut.model_validate(row).model_dump(mode="json") for row in rows]
    return build_list_response(data, total=total, page=params.page, limit=params.limit)


@router.get("/{user_id}", response_model=UserOut)
def get_user(
    user_id: uuid.UUID,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> UserOut:
    """Fetch a single web user by UUID."""
    user = db.get(User, user_id)
    if user is None:
        raise ApiError(404, "NOT_FOUND", "User not found.")
    return UserOut.model_validate(user)


@router.post("", response_model=UserOut, status_code=201)
def create_user(
    payload: UserCreateRequest,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> JSONResponse:
    """Create a new `admin` or `dispatcher` web user (`201 Created` + `Location`)."""
    username = payload.username.strip()
    full_name = payload.full_name.strip()
    if len(username) < 3 or not full_name:
        raise ApiError(422, "VALIDATION_ERROR", "Username (>= 3 chars) and full name required.")

    # Case-insensitive uniqueness check prevents `Admin` vs `admin` lookalike duplicates.
    existing = db.scalar(select(User).where(func.lower(User.username) == username.lower()))
    if existing is not None:
        raise ApiError(409, "CONFLICT", f"Username '{username}' is already taken.")

    user = User(
        username=username,
        full_name=full_name,
        password_hash=hash_password(payload.password),
        role=payload.role,
        is_active=payload.is_active,
    )
    db.add(user)
    db.commit()
    db.refresh(user)

    body = UserOut.model_validate(user).model_dump(mode="json")
    # ITSD 85 B1/B5 convention: POST returns 201 Created plus Location header of new resource.
    return JSONResponse(
        status_code=201,
        content=body,
        headers={"Location": f"/api/v1/users/{user.id}"},
    )


@router.patch("/{user_id}", response_model=UserOut)
def update_user(
    user_id: uuid.UUID,
    payload: UserUpdateRequest,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> UserOut:
    """Update a user's full name, role, active state, or password."""
    user = db.get(User, user_id)
    if user is None:
        raise ApiError(404, "NOT_FOUND", "User not found.")

    # Guard against accidentally locking the only active admin out of the Command Center.
    if user.id == admin.id:
        if payload.is_active is False:
            raise ApiError(422, "VALIDATION_ERROR", "You cannot deactivate your own account.")
        if payload.role is not None and payload.role != "admin":
            raise ApiError(422, "VALIDATION_ERROR", "You cannot demote your own admin role.")

    if payload.full_name is not None:
        cleaned_name = payload.full_name.strip()
        if not cleaned_name:
            raise ApiError(422, "VALIDATION_ERROR", "Full name cannot be blank.")
        user.full_name = cleaned_name
    if payload.role is not None:
        user.role = payload.role
    if payload.is_active is not None:
        user.is_active = payload.is_active
    if payload.password is not None:
        user.password_hash = hash_password(payload.password)

    db.commit()
    db.refresh(user)
    return UserOut.model_validate(user)


@router.delete("/{user_id}", status_code=204)
def delete_user(
    user_id: uuid.UUID,
    admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> Response:
    """Hard-delete a web user account (`204 No Content`)."""
    user = db.get(User, user_id)
    if user is None:
        raise ApiError(404, "NOT_FOUND", "User not found.")
    if user.id == admin.id:
        raise ApiError(422, "VALIDATION_ERROR", "You cannot delete your own account.")

    db.delete(user)
    db.commit()
    return Response(status_code=204)
