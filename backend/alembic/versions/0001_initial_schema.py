"""Initial PostgreSQL 17 + PostGIS schema for SAFER 247 (11 tables).

Revision ID: 0001_initial_schema
Revises:
Create Date: 2026-12-01 17:40:00+08:00
"""

from __future__ import annotations

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op
from geoalchemy2 import Geography, Geometry
from sqlalchemy.dialects import postgresql

# revision identifiers, used by Alembic.
revision: str = "0001_initial_schema"
down_revision: str | Sequence[str] | None = None
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    """Create PostGIS extension, all 11 normalized tables, constraints, and indexes."""
    op.execute("CREATE EXTENSION IF NOT EXISTS postgis")

    # 1. users
    op.create_table(
        "users",
        sa.Column("id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("username", sa.Text(), nullable=False),
        sa.Column("full_name", sa.Text(), nullable=False),
        sa.Column("password_hash", sa.Text(), nullable=False),
        sa.Column("role", sa.Text(), nullable=False),
        sa.Column(
            "is_active", sa.Boolean(), server_default=sa.text("true"), nullable=False
        ),
        sa.Column(
            "created_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.Column(
            "updated_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.CheckConstraint("role IN ('admin', 'dispatcher')", name="ck_users_role"),
        sa.PrimaryKeyConstraint("id", name="pk_users"),
        sa.UniqueConstraint("username", name="uq_users_username"),
    )

    # 2. barangays
    op.create_table(
        "barangays",
        sa.Column("id", sa.BigInteger(), autoincrement=True, nullable=False),
        sa.Column("psgc_code", sa.Text(), nullable=True),
        sa.Column("name", sa.Text(), nullable=False),
        sa.Column("area_km2", sa.Float(), nullable=True),
        sa.Column(
            "boundary",
            Geometry(geometry_type="MULTIPOLYGON", srid=4326, spatial_index=False),
            nullable=False,
        ),
        sa.Column(
            "centroid",
            Geography(geometry_type="POINT", srid=4326, spatial_index=False),
            nullable=False,
        ),
        sa.Column(
            "created_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.PrimaryKeyConstraint("id", name="pk_barangays"),
        sa.UniqueConstraint("name", name="uq_barangays_name"),
        sa.UniqueConstraint("psgc_code", name="uq_barangays_psgc_code"),
    )
    op.create_index(
        "idx_barangays_boundary",
        "barangays",
        ["boundary"],
        unique=False,
        postgresql_using="gist",
    )
    op.create_index(
        "idx_barangays_centroid",
        "barangays",
        ["centroid"],
        unique=False,
        postgresql_using="gist",
    )

    # 3. incident_types
    op.create_table(
        "incident_types",
        sa.Column("id", sa.BigInteger(), autoincrement=True, nullable=False),
        sa.Column("name", sa.Text(), nullable=False),
        sa.Column("description", sa.Text(), nullable=True),
        sa.Column("color_hex", sa.Text(), nullable=False),
        sa.Column(
            "is_system", sa.Boolean(), server_default=sa.text("false"), nullable=False
        ),
        sa.Column(
            "is_active", sa.Boolean(), server_default=sa.text("true"), nullable=False
        ),
        sa.PrimaryKeyConstraint("id", name="pk_incident_types"),
        sa.UniqueConstraint("name", name="uq_incident_types_name"),
    )

    # 4. system_settings
    op.create_table(
        "system_settings",
        sa.Column("key", sa.Text(), nullable=False),
        sa.Column("value", postgresql.JSONB(astext_type=sa.Text()), nullable=False),
        sa.PrimaryKeyConstraint("key", name="pk_system_settings"),
    )

    # 5. responders
    op.create_table(
        "responders",
        sa.Column("id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("call_sign", sa.Text(), nullable=False),
        sa.Column("display_name", sa.Text(), nullable=True),
        sa.Column(
            "team_type", sa.Text(), server_default=sa.text("'General'"), nullable=False
        ),
        sa.Column("assigned_barangay_id", sa.BigInteger(), nullable=True),
        sa.Column(
            "is_registered", sa.Boolean(), server_default=sa.text("true"), nullable=False
        ),
        sa.Column(
            "is_active", sa.Boolean(), server_default=sa.text("true"), nullable=False
        ),
        sa.Column("onboarded_by_user_id", postgresql.UUID(as_uuid=True), nullable=True),
        sa.Column("last_seen_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column(
            "created_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.Column(
            "updated_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.ForeignKeyConstraint(
            ["assigned_barangay_id"],
            ["barangays.id"],
            name="fk_responders_assigned_barangay_id_barangays",
            ondelete="SET NULL",
        ),
        sa.ForeignKeyConstraint(
            ["onboarded_by_user_id"],
            ["users.id"],
            name="fk_responders_onboarded_by_user_id_users",
            ondelete="SET NULL",
        ),
        sa.PrimaryKeyConstraint("id", name="pk_responders"),
        sa.UniqueConstraint("call_sign", name="uq_responders_call_sign"),
    )

    # 6. advisory_templates
    op.create_table(
        "advisory_templates",
        sa.Column("id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("title", sa.Text(), nullable=False),
        sa.Column("category", sa.Text(), nullable=False),
        sa.Column("body", sa.Text(), nullable=False),
        sa.Column("created_by_user_id", postgresql.UUID(as_uuid=True), nullable=True),
        sa.Column(
            "created_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.Column(
            "updated_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.ForeignKeyConstraint(
            ["created_by_user_id"],
            ["users.id"],
            name="fk_advisory_templates_created_by_user_id_users",
            ondelete="SET NULL",
        ),
        sa.PrimaryKeyConstraint("id", name="pk_advisory_templates"),
        sa.UniqueConstraint("title", name="uq_advisory_templates_title"),
    )

    # 7. messages
    op.create_table(
        "messages",
        sa.Column("id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("direction", sa.Text(), nullable=False),
        sa.Column("sender_responder_id", postgresql.UUID(as_uuid=True), nullable=True),
        sa.Column("sender_user_id", postgresql.UUID(as_uuid=True), nullable=True),
        sa.Column("body", sa.Text(), nullable=False),
        sa.Column("raw_tnc2", sa.Text(), nullable=True),
        sa.Column("decoded_payload", postgresql.JSONB(astext_type=sa.Text()), nullable=True),
        sa.Column(
            "location",
            Geography(geometry_type="POINT", srid=4326, spatial_index=False),
            nullable=True,
        ),
        sa.Column("transmission_status", sa.Text(), nullable=False),
        sa.Column("sent_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("received_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column(
            "created_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.CheckConstraint(
            "direction IN ('incoming', 'outgoing')", name="ck_messages_direction"
        ),
        sa.CheckConstraint(
            "transmission_status IN ("
            "'received', 'queued', 'preparing', 'sending', "
            "'audio_complete', 'failed', 'canceled'"
            ")",
            name="ck_messages_transmission_status",
        ),
        sa.ForeignKeyConstraint(
            ["sender_responder_id"],
            ["responders.id"],
            name="fk_messages_sender_responder_id_responders",
            ondelete="SET NULL",
        ),
        sa.ForeignKeyConstraint(
            ["sender_user_id"],
            ["users.id"],
            name="fk_messages_sender_user_id_users",
            ondelete="SET NULL",
        ),
        sa.PrimaryKeyConstraint("id", name="pk_messages"),
    )
    op.create_index("ix_messages_created_at", "messages", ["created_at"], unique=False)
    op.create_index(
        "idx_messages_location",
        "messages",
        ["location"],
        unique=False,
        postgresql_using="gist",
    )

    # 8. message_transmission_attempts
    op.create_table(
        "message_transmission_attempts",
        sa.Column("id", sa.BigInteger(), autoincrement=True, nullable=False),
        sa.Column("message_id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("attempt_number", sa.Integer(), nullable=False),
        sa.Column("status", sa.Text(), nullable=False),
        sa.Column("result_details", sa.Text(), nullable=True),
        sa.Column(
            "attempted_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.CheckConstraint(
            "attempt_number > 0",
            name="ck_message_transmission_attempts_attempt_number_positive",
        ),
        sa.ForeignKeyConstraint(
            ["message_id"],
            ["messages.id"],
            name="fk_message_transmission_attempts_message_id_messages",
            ondelete="CASCADE",
        ),
        sa.PrimaryKeyConstraint("id", name="pk_message_transmission_attempts"),
        sa.UniqueConstraint("message_id", "attempt_number", name="uq_message_tx_attempt"),
    )

    # 9. responder_locations
    op.create_table(
        "responder_locations",
        sa.Column("id", sa.BigInteger(), autoincrement=True, nullable=False),
        sa.Column("responder_id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("barangay_id", sa.BigInteger(), nullable=True),
        sa.Column("received_message_id", postgresql.UUID(as_uuid=True), nullable=True),
        sa.Column(
            "location",
            Geography(geometry_type="POINT", srid=4326, spatial_index=False),
            nullable=False,
        ),
        sa.Column("recorded_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column(
            "received_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.ForeignKeyConstraint(
            ["barangay_id"],
            ["barangays.id"],
            name="fk_responder_locations_barangay_id_barangays",
            ondelete="SET NULL",
        ),
        sa.ForeignKeyConstraint(
            ["received_message_id"],
            ["messages.id"],
            name="fk_responder_locations_received_message_id_messages",
            ondelete="SET NULL",
        ),
        sa.ForeignKeyConstraint(
            ["responder_id"],
            ["responders.id"],
            name="fk_responder_locations_responder_id_responders",
            ondelete="CASCADE",
        ),
        sa.PrimaryKeyConstraint("id", name="pk_responder_locations"),
    )
    op.create_index(
        "idx_responder_locations_location",
        "responder_locations",
        ["location"],
        unique=False,
        postgresql_using="gist",
    )
    op.create_index(
        "ix_responder_locations_responder_recorded",
        "responder_locations",
        ["responder_id", "recorded_at"],
        unique=False,
    )

    # 10. incident_reports
    op.create_table(
        "incident_reports",
        sa.Column("id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("report_code", sa.Text(), nullable=False),
        sa.Column("source_message_id", postgresql.UUID(as_uuid=True), nullable=True),
        sa.Column("incident_type_id", sa.BigInteger(), nullable=True),
        sa.Column("raw_incident_type_name", sa.Text(), nullable=True),
        sa.Column("responder_id", postgresql.UUID(as_uuid=True), nullable=True),
        sa.Column("assigned_responder_id", postgresql.UUID(as_uuid=True), nullable=True),
        sa.Column("created_by_user_id", postgresql.UUID(as_uuid=True), nullable=True),
        sa.Column("barangay_id", sa.BigInteger(), nullable=True),
        sa.Column(
            "location",
            Geography(geometry_type="POINT", srid=4326, spatial_index=False),
            nullable=True,
        ),
        sa.Column("location_description", sa.Text(), nullable=True),
        sa.Column("details", sa.Text(), nullable=False),
        sa.Column("status", sa.Text(), server_default=sa.text("'open'"), nullable=False),
        sa.Column("source", sa.Text(), nullable=False),
        sa.Column("reported_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("verified_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("dispatched_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("resolved_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("dismissed_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column(
            "created_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.Column(
            "updated_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.CheckConstraint(
            "source IN ('rf_aprs', 'manual')", name="ck_incident_reports_source"
        ),
        sa.CheckConstraint(
            "status IN ('open', 'verified', 'dispatched', 'resolved', 'dismissed')",
            name="ck_incident_reports_status",
        ),
        sa.ForeignKeyConstraint(
            ["assigned_responder_id"],
            ["responders.id"],
            name="fk_incident_reports_assigned_responder_id_responders",
            ondelete="SET NULL",
        ),
        sa.ForeignKeyConstraint(
            ["barangay_id"],
            ["barangays.id"],
            name="fk_incident_reports_barangay_id_barangays",
            ondelete="SET NULL",
        ),
        sa.ForeignKeyConstraint(
            ["created_by_user_id"],
            ["users.id"],
            name="fk_incident_reports_created_by_user_id_users",
            ondelete="SET NULL",
        ),
        sa.ForeignKeyConstraint(
            ["incident_type_id"],
            ["incident_types.id"],
            name="fk_incident_reports_incident_type_id_incident_types",
            ondelete="SET NULL",
        ),
        sa.ForeignKeyConstraint(
            ["responder_id"],
            ["responders.id"],
            name="fk_incident_reports_responder_id_responders",
            ondelete="SET NULL",
        ),
        sa.ForeignKeyConstraint(
            ["source_message_id"],
            ["messages.id"],
            name="fk_incident_reports_source_message_id_messages",
            ondelete="SET NULL",
        ),
        sa.PrimaryKeyConstraint("id", name="pk_incident_reports"),
        sa.UniqueConstraint(
            "responder_id", "report_code", name="uq_incident_reports_responder_code"
        ),
        sa.UniqueConstraint(
            "source_message_id", name="uq_incident_reports_source_message_id"
        ),
    )
    op.create_index(
        "idx_incident_reports_location",
        "incident_reports",
        ["location"],
        unique=False,
        postgresql_using="gist",
    )
    op.create_index(
        "ix_incident_reports_reported_at",
        "incident_reports",
        ["reported_at"],
        unique=False,
    )
    op.create_index("ix_incident_reports_status", "incident_reports", ["status"], unique=False)
    op.create_index(
        "uq_incident_reports_manual_code",
        "incident_reports",
        ["report_code"],
        unique=True,
        postgresql_where=sa.text("responder_id IS NULL"),
    )

    # 11. incident_notes
    op.create_table(
        "incident_notes",
        sa.Column("id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("incident_report_id", postgresql.UUID(as_uuid=True), nullable=False),
        sa.Column("user_id", postgresql.UUID(as_uuid=True), nullable=True),
        sa.Column("note", sa.Text(), nullable=False),
        sa.Column(
            "created_at",
            sa.DateTime(timezone=True),
            server_default=sa.text("now()"),
            nullable=False,
        ),
        sa.ForeignKeyConstraint(
            ["incident_report_id"],
            ["incident_reports.id"],
            name="fk_incident_notes_incident_report_id_incident_reports",
            ondelete="CASCADE",
        ),
        sa.ForeignKeyConstraint(
            ["user_id"],
            ["users.id"],
            name="fk_incident_notes_user_id_users",
            ondelete="SET NULL",
        ),
        sa.PrimaryKeyConstraint("id", name="pk_incident_notes"),
    )
    op.create_index(
        "ix_incident_notes_report_created",
        "incident_notes",
        ["incident_report_id", "created_at"],
        unique=False,
    )


def downgrade() -> None:
    """Drop all 11 tables and their indexes in reverse dependency order."""
    op.drop_index("ix_incident_notes_report_created", table_name="incident_notes")
    op.drop_table("incident_notes")

    op.drop_index("uq_incident_reports_manual_code", table_name="incident_reports")
    op.drop_index("ix_incident_reports_status", table_name="incident_reports")
    op.drop_index("ix_incident_reports_reported_at", table_name="incident_reports")
    op.drop_index("idx_incident_reports_location", table_name="incident_reports")
    op.drop_table("incident_reports")

    op.drop_index("ix_responder_locations_responder_recorded", table_name="responder_locations")
    op.drop_index("idx_responder_locations_location", table_name="responder_locations")
    op.drop_table("responder_locations")

    op.drop_table("message_transmission_attempts")

    op.drop_index("idx_messages_location", table_name="messages")
    op.drop_index("ix_messages_created_at", table_name="messages")
    op.drop_table("messages")

    op.drop_table("advisory_templates")
    op.drop_table("responders")
    op.drop_table("system_settings")
    op.drop_table("incident_types")

    op.drop_index("idx_barangays_centroid", table_name="barangays")
    op.drop_index("idx_barangays_boundary", table_name="barangays")
    op.drop_table("barangays")

    op.drop_table("users")
