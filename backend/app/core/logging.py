"""Structured request logging middleware with sensitive-field redaction (B9)."""

from __future__ import annotations

import json
import logging
import time
import uuid
from typing import Any

from starlette.middleware.base import BaseHTTPMiddleware, RequestResponseEndpoint
from starlette.requests import Request
from starlette.responses import Response

logger = logging.getLogger("safer247.http")

SENSITIVE_KEYS: frozenset[str] = frozenset(
    {
        "authorization",
        "password",
        "password_hash",
        "token",
        "access_token",
        "refresh_token",
        "jwt_secret_key",
        "cookie",
        "set-cookie",
    }
)


def redact_sensitive(value: Any) -> Any:
    """Recursively mask sensitive dictionary keys before writing structured logs."""
    if isinstance(value, dict):
        return {
            key: "[REDACTED]" if str(key).lower() in SENSITIVE_KEYS else redact_sensitive(val)
            for key, val in value.items()
        }
    if isinstance(value, list):
        return [redact_sensitive(item) for item in value]
    return value


class RequestLoggingMiddleware(BaseHTTPMiddleware):
    """Emit structured JSON access logs while never logging credentials or tokens."""

    async def dispatch(
        self,
        request: Request,
        call_next: RequestResponseEndpoint,
    ) -> Response:
        request_id = request.headers.get("X-Request-ID") or str(uuid.uuid4())
        request.state.request_id = request_id
        start = time.perf_counter()

        response = await call_next(request)

        latency_ms = round((time.perf_counter() - start) * 1000.0, 2)
        user_id = getattr(request.state, "user_id", None)
        client_ip = request.client.host if request.client else None

        record = {
            "request_id": request_id,
            "method": request.method,
            "path": request.url.path,
            "status_code": response.status_code,
            "latency_ms": latency_ms,
            "user_id": user_id,
            "client_ip": client_ip,
        }
        logger.info(json.dumps(redact_sensitive(record)))
        response.headers["X-Request-ID"] = request_id
        return response
