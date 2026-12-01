"""REST API routers for SAFER 247 Command Center."""

from .auth import router as auth_router
from .barangays import router as barangays_router
from .health import router as health_router
from .incident_types import router as incident_types_router
from .settings import router as settings_router
from .users import router as users_router

__all__ = [
    "auth_router",
    "barangays_router",
    "health_router",
    "incident_types_router",
    "settings_router",
    "users_router",
]
