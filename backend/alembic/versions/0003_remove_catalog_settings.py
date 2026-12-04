"""Remove catalog-sync settings rows (`catalog_version`, `beacon_interval_sec`).

Mobile incident types are fixed (5 + Other) and radio timing is fixed in the app,
so there is nothing to version or sync (PRD 2.2 / 5.1).

Revision ID: 0003_remove_catalog_settings
Revises: 0002_remove_verified_status
Create Date: 2026-12-05 13:00:00+08:00
"""

from __future__ import annotations

from collections.abc import Sequence

from alembic import op

# revision identifiers, used by Alembic.
revision: str = "0003_remove_catalog_settings"
down_revision: str | Sequence[str] | None = "0002_remove_verified_status"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    op.execute(
        "DELETE FROM system_settings WHERE key IN ('catalog_version', 'beacon_interval_sec')"
    )


def downgrade() -> None:
    op.execute(
        "INSERT INTO system_settings (key, value) VALUES "
        "('catalog_version', '1'::jsonb), ('beacon_interval_sec', '300'::jsonb) "
        "ON CONFLICT (key) DO NOTHING"
    )
