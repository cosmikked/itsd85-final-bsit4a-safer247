"""Shared pagination, sorting, and `{data, meta}` list response helpers (B6)."""

from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Annotated, Any

from fastapi import Query
from pydantic import BaseModel

from app.core.errors import ApiError


class PaginationMeta(BaseModel):
    """Pagination metadata matching ITSD 85 Section 6.3."""

    page: int
    limit: int
    total: int
    total_pages: int


@dataclass(frozen=True)
class ListParams:
    """Standard query parameters shared across paginated list endpoints."""

    page: int
    limit: int
    sort: str | None
    q: str | None

    @property
    def offset(self) -> int:
        return (self.page - 1) * self.limit


def get_list_params(
    page: Annotated[int, Query(ge=1, description="1-based page number")] = 1,
    limit: Annotated[int, Query(ge=1, le=100, description="Items per page (1..100)")] = 20,
    sort: Annotated[str | None, Query(description="Sort field, prefix '-' for DESC")] = None,
    q: Annotated[str | None, Query(description="Keyword search string")] = None,
) -> ListParams:
    """FastAPI dependency parsing `?page=&limit=&sort=&q=`."""
    cleaned_q = q.strip() if q and q.strip() else None
    cleaned_sort = sort.strip() if sort and sort.strip() else None
    return ListParams(page=page, limit=limit, sort=cleaned_sort, q=cleaned_q)


def resolve_sort_column(
    sort_param: str | None,
    allowed_fields: dict[str, Any],
    default_order: Any,
) -> Any:
    """Map `?sort=-field` or `?sort=field` onto an allowed SQLAlchemy column order."""
    if not sort_param:
        return default_order

    descending = sort_param.startswith("-")
    field_name = sort_param[1:] if descending else sort_param
    column = allowed_fields.get(field_name)
    if column is None:
        valid = ", ".join(sorted(allowed_fields.keys()))
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            f"Unsupported sort field '{field_name}'.",
            details=[{"field": "sort", "message": f"Allowed fields: {valid}"}],
        )
    return column.desc() if descending else column.asc()


def build_list_response(
    data: list[Any],
    total: int,
    page: int,
    limit: int,
) -> dict[str, Any]:
    """Wrap paginated records in the `{data, meta}` envelope."""
    total_pages = math.ceil(total / limit) if total > 0 else 0
    meta = PaginationMeta(page=page, limit=limit, total=total, total_pages=total_pages)
    return {"data": data, "meta": meta.model_dump()}
