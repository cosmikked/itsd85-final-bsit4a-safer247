"""Core application configuration and error exports (kept DB-free to avoid import cycles)."""

from .config import Settings, get_settings
from .errors import ApiError

__all__ = [
    "ApiError",
    "Settings",
    "get_settings",
]
