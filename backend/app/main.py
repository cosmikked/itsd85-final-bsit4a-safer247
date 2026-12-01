"""FastAPI application factory for SAFER 247 (ITSD 85 Edition)."""

from __future__ import annotations

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware

from app.api import (
    advisory_templates_router,
    auth_router,
    barangays_router,
    dashboard_router,
    health_router,
    incident_reports_router,
    incident_types_router,
    messages_router,
    responders_router,
    rf_router,
    settings_router,
    users_router,
)
from app.core.config import get_settings
from app.core.errors import register_exception_handlers
from app.core.logging import RequestLoggingMiddleware


def create_app() -> FastAPI:
    """Build and configure the FastAPI application instance."""
    settings = get_settings()

    application = FastAPI(
        title="SAFER 247 Command Center API",
        version=settings.app_version,
        description=(
            "APRS Radio-Frequency Emergency Messaging and PostGIS Command Center "
            "REST API for LDRRMO San Fernando, Bukidnon."
        ),
        docs_url="/api/docs",
        redoc_url=None,
        openapi_url="/api/openapi.json",
    )

    application.add_middleware(RequestLoggingMiddleware)
    application.add_middleware(
        CORSMiddleware,
        allow_origins=settings.allowed_origins_list,
        allow_credentials=True,
        allow_methods=["GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"],
        allow_headers=["Authorization", "Content-Type"],
        expose_headers=["Location", "X-Request-ID"],
    )

    register_exception_handlers(application)
    application.include_router(health_router)
    application.include_router(auth_router)
    application.include_router(dashboard_router)
    application.include_router(users_router)
    application.include_router(barangays_router)
    application.include_router(incident_types_router)
    application.include_router(responders_router)
    application.include_router(incident_reports_router)
    application.include_router(messages_router)
    application.include_router(advisory_templates_router)
    application.include_router(rf_router)
    application.include_router(settings_router)

    return application


app = create_app()
