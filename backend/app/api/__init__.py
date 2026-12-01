"""REST API routers for SAFER 247 Command Center."""

from .health import router as health_router

__all__ = ["health_router"]
