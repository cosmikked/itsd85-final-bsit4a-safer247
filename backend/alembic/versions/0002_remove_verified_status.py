"""Remove the `verified` incident status (simplified lifecycle).

Lifecycle becomes `open -> dispatched -> resolved` | `dismissed` (PRD 4.0).
Existing `verified` rows are folded back into `open`, then the
`verified_at` column and the old CHECK constraint are dropped.

Revision ID: 0002_remove_verified_status
Revises: 0001_initial_schema
Create Date: 2026-12-05 12:00:00+08:00
"""

from __future__ import annotations

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

# revision identifiers, used by Alembic.
revision: str = "0002_remove_verified_status"
down_revision: str | Sequence[str] | None = "0001_initial_schema"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None

_STATUS_CK = "ck_incident_reports_status"
_NEW_STATUSES = "status IN ('open', 'dispatched', 'resolved', 'dismissed')"
_OLD_STATUSES = "status IN ('open', 'verified', 'dispatched', 'resolved', 'dismissed')"


def upgrade() -> None:
    # Drop the old CHECK first so the data fix below is not blocked.
    op.drop_constraint(_STATUS_CK, "incident_reports", type_="check")
    # Fold any `verified` rows back into `open` (dispatch is now the verification step).
    op.execute("UPDATE incident_reports SET status = 'open' WHERE status = 'verified'")
    op.create_check_constraint(_STATUS_CK, "incident_reports", _NEW_STATUSES)
    op.drop_column("incident_reports", "verified_at")


def downgrade() -> None:
    op.add_column(
        "incident_reports",
        sa.Column("verified_at", sa.DateTime(timezone=True), nullable=True),
    )
    op.drop_constraint(_STATUS_CK, "incident_reports", type_="check")
    op.create_check_constraint(_STATUS_CK, "incident_reports", _OLD_STATUSES)
