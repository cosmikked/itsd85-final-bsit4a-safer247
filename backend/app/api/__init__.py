"""REST API routers for SAFER 247 Command Center."""

from .advisory_templates import router as advisory_templates_router
from .auth import router as auth_router
from .barangays import router as barangays_router
from .dashboard import router as dashboard_router
from .health import router as health_router
from .incident_reports import router as incident_reports_router
from .incident_types import router as incident_types_router
from .messages import router as messages_router
from .responders import router as responders_router
from .rf import router as rf_router
from .settings import router as settings_router
from .users import router as users_router

__all__ = [
    "advisory_templates_router",
    "auth_router",
    "barangays_router",
    "dashboard_router",
    "health_router",
    "incident_reports_router",
    "incident_types_router",
    "messages_router",
    "responders_router",
    "rf_router",
    "settings_router",
    "users_router",
]
