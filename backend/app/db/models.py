"""SQLAlchemy 2.0 + GeoAlchemy2 ORM models for SAFER 247 (11 normalized tables)."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Any

from geoalchemy2 import Geography, Geometry
from sqlalchemy import (
    BigInteger,
    Boolean,
    CheckConstraint,
    DateTime,
    Float,
    ForeignKey,
    Index,
    Integer,
    Text,
    UniqueConstraint,
    func,
    text,
)
from sqlalchemy.dialects.postgresql import JSONB, UUID
from sqlalchemy.orm import Mapped, mapped_column, relationship

from .session import Base

USER_ROLES = ("admin", "dispatcher")
MESSAGE_DIRECTIONS = ("incoming", "outgoing")
TRANSMISSION_STATUSES = (
    "received",
    "queued",
    "preparing",
    "sending",
    "audio_complete",
    "failed",
    "canceled",
)
INCIDENT_STATUSES = ("open", "verified", "dispatched", "resolved", "dismissed")
INCIDENT_SOURCES = ("rf_aprs", "manual")


class User(Base):
    """Command Center web operator accounts (`admin` and `dispatcher`)."""

    __tablename__ = "users"
    __table_args__ = (
        CheckConstraint("role IN ('admin', 'dispatcher')", name="role"),
    )

    id: Mapped[uuid.UUID] = mapped_column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    username: Mapped[str] = mapped_column(Text, unique=True, nullable=False)
    full_name: Mapped[str] = mapped_column(Text, nullable=False)
    password_hash: Mapped[str] = mapped_column(Text, nullable=False)
    role: Mapped[str] = mapped_column(Text, nullable=False)
    is_active: Mapped[bool] = mapped_column(
        Boolean, nullable=False, default=True, server_default=text("true")
    )
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=func.now(),
        onupdate=func.now(),
    )


class Barangay(Base):
    """Official PSGC San Fernando, Bukidnon barangay polygons and centroids."""

    __tablename__ = "barangays"

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    psgc_code: Mapped[str | None] = mapped_column(Text, unique=True, nullable=True)
    name: Mapped[str] = mapped_column(Text, unique=True, nullable=False)
    area_km2: Mapped[float | None] = mapped_column(Float, nullable=True)
    boundary: Mapped[Any] = mapped_column(
        Geometry(geometry_type="MULTIPOLYGON", srid=4326, spatial_index=True),
        nullable=False,
    )
    centroid: Mapped[Any] = mapped_column(
        Geography(geometry_type="POINT", srid=4326, spatial_index=True),
        nullable=False,
    )
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )


class IncidentType(Base):
    """Incident categories synced offline to mobile via S247:1 QR payloads."""

    __tablename__ = "incident_types"

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    name: Mapped[str] = mapped_column(Text, unique=True, nullable=False)
    description: Mapped[str | None] = mapped_column(Text, nullable=True)
    color_hex: Mapped[str] = mapped_column(Text, nullable=False)
    is_system: Mapped[bool] = mapped_column(
        Boolean, nullable=False, default=False, server_default=text("false")
    )
    is_active: Mapped[bool] = mapped_column(
        Boolean, nullable=False, default=True, server_default=text("true")
    )


class Responder(Base):
    """Field responder units operating offline via APRS/AFSK radio."""

    __tablename__ = "responders"

    id: Mapped[uuid.UUID] = mapped_column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    call_sign: Mapped[str] = mapped_column(Text, unique=True, nullable=False)
    display_name: Mapped[str | None] = mapped_column(Text, nullable=True)
    team_type: Mapped[str] = mapped_column(
        Text, nullable=False, default="General", server_default=text("'General'")
    )
    assigned_barangay_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("barangays.id", ondelete="SET NULL"), nullable=True
    )
    is_registered: Mapped[bool] = mapped_column(
        Boolean, nullable=False, default=True, server_default=text("true")
    )
    is_active: Mapped[bool] = mapped_column(
        Boolean, nullable=False, default=True, server_default=text("true")
    )
    onboarded_by_user_id: Mapped[uuid.UUID | None] = mapped_column(
        UUID(as_uuid=True), ForeignKey("users.id", ondelete="SET NULL"), nullable=True
    )
    last_seen_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=func.now(),
        onupdate=func.now(),
    )

    assigned_barangay: Mapped[Barangay | None] = relationship("Barangay")
    onboarded_by_user: Mapped[User | None] = relationship("User")
    locations: Mapped[list[ResponderLocation]] = relationship(
        "ResponderLocation", back_populates="responder", cascade="all, delete-orphan"
    )


class Message(Base):
    """Two-way APRS RF packet log (incoming RX and outgoing TX broadcasts)."""

    __tablename__ = "messages"
    __table_args__ = (
        CheckConstraint("direction IN ('incoming', 'outgoing')", name="direction"),
        CheckConstraint(
            "transmission_status IN ("
            "'received', 'queued', 'preparing', 'sending', 'audio_complete', 'failed', 'canceled'"
            ")",
            name="transmission_status",
        ),
    )

    id: Mapped[uuid.UUID] = mapped_column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    direction: Mapped[str] = mapped_column(Text, nullable=False)
    sender_responder_id: Mapped[uuid.UUID | None] = mapped_column(
        UUID(as_uuid=True), ForeignKey("responders.id", ondelete="SET NULL"), nullable=True
    )
    sender_user_id: Mapped[uuid.UUID | None] = mapped_column(
        UUID(as_uuid=True), ForeignKey("users.id", ondelete="SET NULL"), nullable=True
    )
    body: Mapped[str] = mapped_column(Text, nullable=False)
    raw_tnc2: Mapped[str | None] = mapped_column(Text, nullable=True)
    decoded_payload: Mapped[dict[str, Any] | None] = mapped_column(JSONB, nullable=True)
    location: Mapped[Any | None] = mapped_column(
        Geography(geometry_type="POINT", srid=4326, spatial_index=True),
        nullable=True,
    )
    transmission_status: Mapped[str] = mapped_column(Text, nullable=False)
    sent_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    received_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now(), index=True
    )

    sender_responder: Mapped[Responder | None] = relationship("Responder")
    sender_user: Mapped[User | None] = relationship("User")
    transmission_attempts: Mapped[list[MessageTransmissionAttempt]] = relationship(
        "MessageTransmissionAttempt", back_populates="message", cascade="all, delete-orphan"
    )


class MessageTransmissionAttempt(Base):
    """Per-attempt audio modulation/playback audit trail for outgoing messages."""

    __tablename__ = "message_transmission_attempts"
    __table_args__ = (
        CheckConstraint("attempt_number > 0", name="attempt_number_positive"),
        UniqueConstraint("message_id", "attempt_number", name="uq_message_tx_attempt"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    message_id: Mapped[uuid.UUID] = mapped_column(
        UUID(as_uuid=True), ForeignKey("messages.id", ondelete="CASCADE"), nullable=False
    )
    attempt_number: Mapped[int] = mapped_column(Integer, nullable=False)
    status: Mapped[str] = mapped_column(Text, nullable=False)
    result_details: Mapped[str | None] = mapped_column(Text, nullable=True)
    attempted_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )

    message: Mapped[Message] = relationship("Message", back_populates="transmission_attempts")


class ResponderLocation(Base):
    """Historical [BCN] GPS breadcrumbs for Map trails and nearest-responder queries."""

    __tablename__ = "responder_locations"
    __table_args__ = (
        Index("ix_responder_locations_responder_recorded", "responder_id", "recorded_at"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    responder_id: Mapped[uuid.UUID] = mapped_column(
        UUID(as_uuid=True), ForeignKey("responders.id", ondelete="CASCADE"), nullable=False
    )
    barangay_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("barangays.id", ondelete="SET NULL"), nullable=True
    )
    received_message_id: Mapped[uuid.UUID | None] = mapped_column(
        UUID(as_uuid=True), ForeignKey("messages.id", ondelete="SET NULL"), nullable=True
    )
    location: Mapped[Any] = mapped_column(
        Geography(geometry_type="POINT", srid=4326, spatial_index=True),
        nullable=False,
    )
    recorded_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    received_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )

    responder: Mapped[Responder] = relationship("Responder", back_populates="locations")
    barangay: Mapped[Barangay | None] = relationship("Barangay")
    received_message: Mapped[Message | None] = relationship("Message")


class AdvisoryTemplate(Base):
    """Web-only reusable <= 175-char APRS advisory broadcast templates."""

    __tablename__ = "advisory_templates"

    id: Mapped[uuid.UUID] = mapped_column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    title: Mapped[str] = mapped_column(Text, unique=True, nullable=False)
    category: Mapped[str] = mapped_column(Text, nullable=False)
    body: Mapped[str] = mapped_column(Text, nullable=False)
    created_by_user_id: Mapped[uuid.UUID | None] = mapped_column(
        UUID(as_uuid=True), ForeignKey("users.id", ondelete="SET NULL"), nullable=True
    )
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=func.now(),
        onupdate=func.now(),
    )

    created_by_user: Mapped[User | None] = relationship("User")


class IncidentReport(Base):
    """Emergency incident reports from RF [IR] packets or manual operator logs."""

    __tablename__ = "incident_reports"
    __table_args__ = (
        CheckConstraint(
            "status IN ('open', 'verified', 'dispatched', 'resolved', 'dismissed')",
            name="status",
        ),
        CheckConstraint("source IN ('rf_aprs', 'manual')", name="source"),
        UniqueConstraint("responder_id", "report_code", name="uq_incident_reports_responder_code"),
        Index(
            "uq_incident_reports_manual_code",
            "report_code",
            unique=True,
            postgresql_where=text("responder_id IS NULL"),
        ),
        Index("ix_incident_reports_status", "status"),
    )

    id: Mapped[uuid.UUID] = mapped_column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    report_code: Mapped[str] = mapped_column(Text, nullable=False)
    source_message_id: Mapped[uuid.UUID | None] = mapped_column(
        UUID(as_uuid=True),
        ForeignKey("messages.id", ondelete="SET NULL"),
        unique=True,
        nullable=True,
    )
    incident_type_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("incident_types.id", ondelete="SET NULL"), nullable=True
    )
    raw_incident_type_name: Mapped[str | None] = mapped_column(Text, nullable=True)
    responder_id: Mapped[uuid.UUID | None] = mapped_column(
        UUID(as_uuid=True), ForeignKey("responders.id", ondelete="SET NULL"), nullable=True
    )
    assigned_responder_id: Mapped[uuid.UUID | None] = mapped_column(
        UUID(as_uuid=True), ForeignKey("responders.id", ondelete="SET NULL"), nullable=True
    )
    created_by_user_id: Mapped[uuid.UUID | None] = mapped_column(
        UUID(as_uuid=True), ForeignKey("users.id", ondelete="SET NULL"), nullable=True
    )
    barangay_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("barangays.id", ondelete="SET NULL"), nullable=True
    )
    location: Mapped[Any | None] = mapped_column(
        Geography(geometry_type="POINT", srid=4326, spatial_index=True),
        nullable=True,
    )
    location_description: Mapped[str | None] = mapped_column(Text, nullable=True)
    details: Mapped[str] = mapped_column(Text, nullable=False)
    status: Mapped[str] = mapped_column(
        Text, nullable=False, default="open", server_default=text("'open'")
    )
    source: Mapped[str] = mapped_column(Text, nullable=False)
    reported_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, index=True
    )
    verified_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    dispatched_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    resolved_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    dismissed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )
    updated_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True),
        nullable=False,
        server_default=func.now(),
        onupdate=func.now(),
    )

    source_message: Mapped[Message | None] = relationship("Message")
    incident_type: Mapped[IncidentType | None] = relationship("IncidentType")
    # Explicit foreign_keys resolve ambiguity between reporter and dispatched unit FKs.
    reporter: Mapped[Responder | None] = relationship("Responder", foreign_keys=[responder_id])
    assigned_responder: Mapped[Responder | None] = relationship(
        "Responder", foreign_keys=[assigned_responder_id]
    )
    created_by_user: Mapped[User | None] = relationship("User", foreign_keys=[created_by_user_id])
    barangay: Mapped[Barangay | None] = relationship("Barangay")
    notes: Mapped[list[IncidentNote]] = relationship(
        "IncidentNote", back_populates="incident_report", cascade="all, delete-orphan"
    )


class IncidentNote(Base):
    """Operational timeline notes and automated RF ACK entries on an incident."""

    __tablename__ = "incident_notes"
    __table_args__ = (
        Index("ix_incident_notes_report_created", "incident_report_id", "created_at"),
    )

    id: Mapped[uuid.UUID] = mapped_column(UUID(as_uuid=True), primary_key=True, default=uuid.uuid4)
    incident_report_id: Mapped[uuid.UUID] = mapped_column(
        UUID(as_uuid=True), ForeignKey("incident_reports.id", ondelete="CASCADE"), nullable=False
    )
    user_id: Mapped[uuid.UUID | None] = mapped_column(
        UUID(as_uuid=True), ForeignKey("users.id", ondelete="SET NULL"), nullable=True
    )
    note: Mapped[str] = mapped_column(Text, nullable=False)
    created_at: Mapped[datetime] = mapped_column(
        DateTime(timezone=True), nullable=False, server_default=func.now()
    )

    incident_report: Mapped[IncidentReport] = relationship(
        "IncidentReport", back_populates="notes"
    )
    user: Mapped[User | None] = relationship("User")


class SystemSetting(Base):
    """Key-value operational configuration singleton (HQ coords, RF timing, catalog version)."""

    __tablename__ = "system_settings"

    key: Mapped[str] = mapped_column(Text, primary_key=True)
    value: Mapped[Any] = mapped_column(JSONB, nullable=False)
