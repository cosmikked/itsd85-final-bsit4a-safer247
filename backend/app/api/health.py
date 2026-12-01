"""Public health check endpoint reporting DB and rf-gateway readiness (B8, T3)."""

from __future__ import annotations

import httpx
from fastapi import APIRouter
from fastapi.responses import JSONResponse
from pydantic import BaseModel
from sqlalchemy import text

from app.core.config import get_settings
from app.db.session import get_engine

router = APIRouter(tags=["Health"])


class HealthResponse(BaseModel):
    """Health payload conforming to ITSD 85 B8 (`status`, `version`, `database`, `rf_gateway`)."""

    status: str
    version: str
    database: str
    rf_gateway: str


def check_database() -> str:
    """Return `connected` if PostgreSQL responds to `SELECT 1`, else `disconnected`."""
    try:
        # Lightweight query to confirm PostgreSQL is reachable and accepting connections.
        with get_engine().connect() as conn:
            conn.execute(text("SELECT 1"))
        return "connected"
    except Exception:
        return "disconnected"


def check_rf_gateway(rf_gateway_url: str) -> str:
    """Probe the internal `rf-gateway` `/health` endpoint with a short timeout."""
    url = f"{rf_gateway_url.rstrip('/')}/health"
    try:
        # Short 2s timeout ensures `/api/health` stays fast even if rf-gateway is down.
        resp = httpx.get(url, timeout=2.0)
        if resp.status_code == 200:
            body = resp.json()
            if isinstance(body, dict) and body.get("status") == "ok":
                return "connected"
            # Container responded HTTP 200, but Direwolf or KISS TCP isn't fully ready yet.
            return "degraded"
        return "offline"
    except (httpx.HTTPError, OSError, ValueError):
        return "offline"


@router.get("/api/health", response_model=HealthResponse)
def health_check() -> JSONResponse:
    """Public service health check (returns 200 even when `rf-gateway` is offline per T3)."""
    settings = get_settings()
    db_status = check_database()
    rf_status = check_rf_gateway(settings.rf_gateway_url)

    # DB downtime makes the whole API unusable (503). If only `rf-gateway` is offline (T3),
    # return HTTP 200 `degraded` so the web UI stays up and shows the offline warning banner.
    if db_status != "connected":
        overall_status = "unhealthy"
        http_status = 503
    elif rf_status == "connected":
        overall_status = "ok"
        http_status = 200
    else:
        overall_status = "degraded"
        http_status = 200

    payload = HealthResponse(
        status=overall_status,
        version=settings.app_version,
        database=db_status,
        rf_gateway=rf_status,
    )
    return JSONResponse(status_code=http_status, content=payload.model_dump())
