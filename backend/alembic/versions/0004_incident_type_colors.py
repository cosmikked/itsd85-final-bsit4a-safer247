"""Give the 5 baseline incident types clearly distinct colours.

Fire/Medical were both red and Vehicular Accident/Landslide both orange, which made
badges and chart bars hard to tell apart. Only rows still holding the old default
colour are changed, so admin-customised colours are preserved.

Revision ID: 0004_incident_type_colors
Revises: 0003_remove_catalog_settings
Create Date: 2026-12-05 15:00:00+08:00
"""

from __future__ import annotations

from collections.abc import Sequence

from alembic import op

# revision identifiers, used by Alembic.
revision: str = "0004_incident_type_colors"
down_revision: str | Sequence[str] | None = "0003_remove_catalog_settings"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None

# (name, old default, new colour)
_CHANGES: tuple[tuple[str, str, str], ...] = (
    ("Vehicular Accident", "#D97706", "#EAB308"),
    ("Medical", "#E11D48", "#16A34A"),
    ("Landslide", "#EA580C", "#7C3AED"),
)


def _recolor(from_index: int, to_index: int) -> None:
    for change in _CHANGES:
        name = change[0]
        old, new = change[from_index], change[to_index]
        op.execute(
            f"UPDATE incident_types SET color_hex = '{new}' "
            f"WHERE name = '{name}' AND is_system = true AND upper(color_hex) = '{old}'"
        )


def upgrade() -> None:
    _recolor(1, 2)


def downgrade() -> None:
    _recolor(2, 1)
