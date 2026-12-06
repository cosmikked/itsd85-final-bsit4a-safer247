"""Reusable APRS Advisory Templates CRUD endpoints (`/api/v1/advisory-templates/*`)."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Annotated, Any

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
from app.core.security import require_admin, require_auth
from app.db.models import AdvisoryTemplate, User
from app.db.session import get_db
from app.radio.codecs.safer_tag import MAX_BODY_LENGTH, validate_ascii_line

router = APIRouter(prefix="/api/v1/advisory-templates", tags=["Advisory Templates"])


class AdvisoryTemplateOut(BaseModel):
    """Serialized reusable APRS broadcast template."""

    model_config = ConfigDict(from_attributes=True)

    id: uuid.UUID
    title: str
    category: str
    body: str
    created_by_user_id: uuid.UUID | None
    created_at: datetime
    updated_at: datetime


class AdvisoryTemplateListResponse(BaseModel):
    """Paginated advisory template list envelope."""

    data: list[AdvisoryTemplateOut]
    meta: dict[str, int]


class AdvisoryTemplateCreateRequest(BaseModel):
    """Payload to create a <= 175-char ASCII APRS advisory template."""

    title: str = Field(min_length=1, max_length=120)
    category: str = Field(min_length=1, max_length=60)
    body: str = Field(min_length=1, max_length=MAX_BODY_LENGTH)


class AdvisoryTemplateUpdateRequest(BaseModel):
    """Partial update payload for an advisory template."""

    model_config = ConfigDict(extra="forbid")

    title: str | None = Field(default=None, min_length=1, max_length=120)
    category: str | None = Field(default=None, min_length=1, max_length=60)
    body: str | None = Field(default=None, min_length=1, max_length=MAX_BODY_LENGTH)


def _validate_template_body(raw_body: str) -> str:
    # Trim blank padding and verify the message fits the 175-char single-line APRS [QM] budget.
    cleaned = raw_body.strip()
    if not cleaned:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "Template body cannot be blank.",
            details=[{"field": "body", "message": "Template body is required."}],
        )
    if len(cleaned) > MAX_BODY_LENGTH:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            f"Template body exceeds {MAX_BODY_LENGTH} characters.",
            details=[{"field": "body", "message": f"Max {MAX_BODY_LENGTH} chars."}],
        )
    # Enforce printable ASCII (`0x20..0x7E`) with zero newlines so radio frames never break.
    try:
        validate_ascii_line(cleaned, "Template body")
    except ValueError as exc:
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            str(exc),
            details=[{"field": "body", "message": str(exc)}],
        ) from exc
    return cleaned


@router.get("", response_model=AdvisoryTemplateListResponse)
def list_advisory_templates(
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
    params: Annotated[ListParams, Depends(get_list_params)],
    category: Annotated[str | None, Query()] = None,
) -> dict[str, Any]:
    """List reusable APRS advisory templates with filtering, search, and sorting."""
    filters = []
    if category and category.strip():
        filters.append(func.lower(AdvisoryTemplate.category) == category.strip().lower())
    if params.q:
        pattern = f"%{params.q}%"
        filters.append(
            or_(
                AdvisoryTemplate.title.ilike(pattern),
                AdvisoryTemplate.category.ilike(pattern),
                AdvisoryTemplate.body.ilike(pattern),
            )
        )

    total = int(
        db.scalar(select(func.count()).select_from(AdvisoryTemplate).where(*filters)) or 0
    )
    order_expr = resolve_sort_column(
        params.sort,
        {
            "title": AdvisoryTemplate.title,
            "category": AdvisoryTemplate.category,
            "created_at": AdvisoryTemplate.created_at,
            "updated_at": AdvisoryTemplate.updated_at,
        },
        AdvisoryTemplate.updated_at.desc(),
    )

    rows = db.scalars(
        select(AdvisoryTemplate)
        .where(*filters)
        .order_by(order_expr)
        .offset(params.offset)
        .limit(params.limit)
    ).all()
    data = [AdvisoryTemplateOut.model_validate(row).model_dump(mode="json") for row in rows]
    return build_list_response(data, total=total, page=params.page, limit=params.limit)


@router.get("/{template_id}", response_model=AdvisoryTemplateOut)
def get_advisory_template(
    template_id: uuid.UUID,
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> AdvisoryTemplateOut:
    """Fetch a single advisory template by UUID."""
    item = db.get(AdvisoryTemplate, template_id)
    if item is None:
        raise ApiError(404, "NOT_FOUND", "Advisory template not found.")
    return AdvisoryTemplateOut.model_validate(item)


@router.post("", response_model=AdvisoryTemplateOut, status_code=201)
def create_advisory_template(
    payload: AdvisoryTemplateCreateRequest,
    user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> JSONResponse:
    """Create a reusable APRS advisory template (`201 Created` + `Location`)."""
    title = payload.title.strip()
    category = payload.category.strip()
    if not title or not category:
        raise ApiError(422, "VALIDATION_ERROR", "Title and category cannot be blank.")
    body = _validate_template_body(payload.body)

    # Both admin and dispatcher may create/edit advisory templates,
    # while DELETE below is restricted to `admin` only (B4 RBAC matrix).
    existing = db.scalar(
        select(AdvisoryTemplate).where(func.lower(AdvisoryTemplate.title) == title.lower())
    )
    if existing is not None:
        raise ApiError(409, "CONFLICT", f"Advisory template '{title}' already exists.")

    item = AdvisoryTemplate(
        title=title,
        category=category,
        body=body,
        created_by_user_id=user.id,
    )
    db.add(item)
    db.commit()
    db.refresh(item)

    out = AdvisoryTemplateOut.model_validate(item).model_dump(mode="json")
    return JSONResponse(
        status_code=201,
        content=out,
        headers={"Location": f"/api/v1/advisory-templates/{item.id}"},
    )


@router.patch("/{template_id}", response_model=AdvisoryTemplateOut)
def update_advisory_template(
    template_id: uuid.UUID,
    payload: AdvisoryTemplateUpdateRequest,
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> AdvisoryTemplateOut:
    """Update an advisory template (`admin` or `dispatcher`)."""
    item = db.get(AdvisoryTemplate, template_id)
    if item is None:
        raise ApiError(404, "NOT_FOUND", "Advisory template not found.")

    if payload.title is not None:
        new_title = payload.title.strip()
        if not new_title:
            raise ApiError(422, "VALIDATION_ERROR", "Title cannot be blank.")
        dup = db.scalar(
            select(AdvisoryTemplate).where(
                func.lower(AdvisoryTemplate.title) == new_title.lower(),
                AdvisoryTemplate.id != template_id,
            )
        )
        if dup is not None:
            raise ApiError(409, "CONFLICT", f"Advisory template '{new_title}' already exists.")
        item.title = new_title

    if payload.category is not None:
        new_category = payload.category.strip()
        if not new_category:
            raise ApiError(422, "VALIDATION_ERROR", "Category cannot be blank.")
        item.category = new_category

    if payload.body is not None:
        item.body = _validate_template_body(payload.body)

    db.commit()
    db.refresh(item)
    return AdvisoryTemplateOut.model_validate(item)


@router.delete("/{template_id}", status_code=204)
def delete_advisory_template(
    template_id: uuid.UUID,
    _admin: Annotated[User, Depends(require_admin)],
    db: Annotated[Session, Depends(get_db)],
) -> Response:
    """Delete an advisory template (`204 No Content`, Admin-only)."""
    item = db.get(AdvisoryTemplate, template_id)
    if item is None:
        raise ApiError(404, "NOT_FOUND", "Advisory template not found.")
    db.delete(item)
    db.commit()
    return Response(status_code=204)
