"""Typed environment configuration for SAFER 247 backend."""

from __future__ import annotations

from functools import lru_cache
from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

from app.radio.protocol import SAFER247_NETWORK_SOURCE

REPO_ROOT = Path(__file__).resolve().parents[3]
BACKEND_ROOT = Path(__file__).resolve().parents[2]


class Settings(BaseSettings):
    """Application settings loaded from environment variables or `.env` files."""

    model_config = SettingsConfigDict(
        env_file=(REPO_ROOT / ".env", BACKEND_ROOT / ".env"),
        env_file_encoding="utf-8",
        # Root `.env` also holds Docker Compose / Postgres / Cloudflare keys.
        extra="ignore",
    )

    # --- Application & CORS ---
    app_env: str = "development"
    app_version: str = "dev"
    app_allowed_origins: str = "http://localhost:5173,http://localhost:8080"

    # --- PostgreSQL 17 + PostGIS (D3: never hard-code real credentials) ---
    database_url: str = ""

    # --- Authentication & Rate Limiting (B3, Q4, Q5) ---
    jwt_secret_key: str = ""
    jwt_access_token_expire_minutes: int = 60
    jwt_refresh_token_expire_days: int = 7
    login_rate_limit_max_attempts: int = 5
    login_rate_limit_window_seconds: int = 60

    # --- Seed Demo Accounts ---
    seed_admin_username: str = "admin"
    seed_admin_password: str = ""
    seed_dispatcher_username: str = "dispatcher"
    seed_dispatcher_password: str = ""

    # --- RF Gateway & Station Defaults ---
    rf_gateway_url: str = "http://rf-gateway:8100"
    rf_default_txdelay_ms: int = 600
    rf_default_beacon_interval_sec: int = 300
    hq_latitude: float = 7.9186
    hq_longitude: float = 125.3286

    @property
    def rf_network_source(self) -> str:
        """Fixed AX.25 network source call sign (`S247`) used across Web and Mobile."""
        return SAFER247_NETWORK_SOURCE

    @property
    def allowed_origins_list(self) -> list[str]:
        """Parse comma-separated CORS origins into a clean list."""
        return [origin.strip() for origin in self.app_allowed_origins.split(",") if origin.strip()]

    @property
    def is_production(self) -> bool:
        """Return True when running in production environment mode."""
        return self.app_env.strip().lower() == "production"

    def require_database_url(self) -> str:
        """Return configured DATABASE_URL or fail loudly if missing."""
        if not self.database_url.strip():
            raise RuntimeError(
                "DATABASE_URL is not configured. Set it in .env or environment variables."
            )
        return self.database_url

    def require_jwt_secret_key(self) -> str:
        """Return configured JWT_SECRET_KEY or fail loudly if missing/too short."""
        if len(self.jwt_secret_key.strip()) < 32:
            raise RuntimeError("JWT_SECRET_KEY must be configured (at least 32 characters).")
        return self.jwt_secret_key


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    """Return cached singleton Settings instance."""
    return Settings()
