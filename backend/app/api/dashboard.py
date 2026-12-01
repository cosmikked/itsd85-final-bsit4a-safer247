"""Operations Dashboard analytics summary endpoint (`/api/v1/dashboard/summary`)."""

from __future__ import annotations

from datetime import UTC, datetime, timedelta
from typing import Annotated

from fastapi import APIRouter, Depends
from pydantic import BaseModel
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.api.health import check_rf_gateway
from app.api.incident_reports import (
    IncidentReportOut,
    _incident_select_statement,
    _row_to_incident_out,
)
from app.core.config import get_settings
from app.core.security import require_auth
from app.db.models import (
    INCIDENT_STATUSES,
    Barangay,
    IncidentReport,
    IncidentType,
    Message,
    Responder,
    User,
)
from app.db.session import get_db

router = APIRouter(prefix="/api/v1/dashboard", tags=["Dashboard"])


class StatusCountOut(BaseModel):
    status: str
    count: int


class TypeCountOut(BaseModel):
    name: str
    color_hex: str
    count: int


class BarangayCountOut(BaseModel):
    barangay_id: int | None
    name: str
    count: int


class DailyTimelinePointOut(BaseModel):
    date: str
    count: int


class DashboardSummaryOut(BaseModel):
    """KPI metrics, distributions, timeline, recent incidents, and RF health."""

    total_incidents: int
    open_incidents: int
    verified_incidents: int
    dispatched_incidents: int
    resolved_incidents: int
    dismissed_incidents: int
    registered_responders: int
    unregistered_responders: int
    active_responders: int
    total_messages: int
    rf_gateway_status: str
    by_status: list[StatusCountOut]
    by_type: list[TypeCountOut]
    by_barangay: list[BarangayCountOut]
    timeline_daily: list[DailyTimelinePointOut]
    recent_incidents: list[IncidentReportOut]


@router.get("/summary", response_model=DashboardSummaryOut)
def get_dashboard_summary(
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> DashboardSummaryOut:
    """Return operational KPIs, distributions, 14-day timeline, and recent incidents."""
    # Group incident counts by lifecycle status and guarantee all 5 keys appear in `by_status`.
    status_rows = db.execute(
        select(IncidentReport.status, func.count(IncidentReport.id))
        .group_by(IncidentReport.status)
    ).all()
    status_counts = {str(status): int(cnt) for status, cnt in status_rows}
    by_status = [
        StatusCountOut(status=st, count=status_counts.get(st, 0))
        for st in INCIDENT_STATUSES
    ]
    total_incidents = sum(status_counts.values())

    # Group by official IncidentType; reports with unlisted RF types bucket into "Unlisted".
    type_rows = db.execute(
        select(
            func.coalesce(IncidentType.name, "Unlisted").label("name"),
            func.coalesce(IncidentType.color_hex, "#64748B").label("color_hex"),
            func.count(IncidentReport.id).label("cnt"),
        )
        .outerjoin(IncidentType, IncidentReport.incident_type_id == IncidentType.id)
        .group_by(IncidentType.name, IncidentType.color_hex)
        .order_by(func.count(IncidentReport.id).desc())
    ).all()
    by_type = [
        TypeCountOut(name=str(name), color_hex=str(color_hex), count=int(cnt))
        for name, color_hex, cnt in type_rows
    ]

    # Group by resolved Barangay; no-GPS `:ALL` reports without a barangay fall into "Unassigned".
    bg_rows = db.execute(
        select(
            Barangay.id,
            func.coalesce(Barangay.name, "Unassigned").label("name"),
            func.count(IncidentReport.id).label("cnt"),
        )
        .outerjoin(Barangay, IncidentReport.barangay_id == Barangay.id)
        .group_by(Barangay.id, Barangay.name)
        .order_by(func.count(IncidentReport.id).desc())
    ).all()
    by_barangay = [
        BarangayCountOut(barangay_id=bg_id, name=str(name), count=int(cnt))
        for bg_id, name, cnt in bg_rows
    ]

    # Build a dense 14-day UTC series so chart axes stay continuous even on zero-incident days.
    today_utc = datetime.now(UTC).date()
    start_day = today_utc - timedelta(days=13)
    day_bucket = func.date_trunc("day", IncidentReport.reported_at).label("day")
    timeline_rows = db.execute(
        select(day_bucket, func.count(IncidentReport.id))
        .where(IncidentReport.reported_at >= datetime.combine(start_day, datetime.min.time(), UTC))
        .group_by(day_bucket)
    ).all()
    counts_by_day = {day.date(): int(cnt) for day, cnt in timeline_rows if day is not None}
    timeline_daily = [
        DailyTimelinePointOut(
            date=(start_day + timedelta(days=offset)).isoformat(),
            count=counts_by_day.get(start_day + timedelta(days=offset), 0),
        )
        for offset in range(14)
    ]

    registered_responders = int(
        db.scalar(
            select(func.count()).select_from(Responder).where(Responder.is_registered.is_(True))
        )
        or 0
    )
    unregistered_responders = int(
        db.scalar(
            select(func.count()).select_from(Responder).where(Responder.is_registered.is_(False))
        )
        or 0
    )
    active_responders = int(
        db.scalar(select(func.count()).select_from(Responder).where(Responder.is_active.is_(True)))
        or 0
    )
    total_messages = int(db.scalar(select(func.count()).select_from(Message)) or 0)

    recent_rows = (
        db.execute(
            _incident_select_statement()
            .order_by(IncidentReport.reported_at.desc())
            .limit(5)
        )
        .mappings()
        .all()
    )
    recent_incidents = [_row_to_incident_out(row) for row in recent_rows]

    rf_status = check_rf_gateway(get_settings().rf_gateway_url)

    return DashboardSummaryOut(
        total_incidents=total_incidents,
        open_incidents=status_counts.get("open", 0),
        verified_incidents=status_counts.get("verified", 0),
        dispatched_incidents=status_counts.get("dispatched", 0),
        resolved_incidents=status_counts.get("resolved", 0),
        dismissed_incidents=status_counts.get("dismissed", 0),
        registered_responders=registered_responders,
        unregistered_responders=unregistered_responders,
        active_responders=active_responders,
        total_messages=total_messages,
        rf_gateway_status=rf_status,
        by_status=by_status,
        by_type=by_type,
        by_barangay=by_barangay,
        timeline_daily=timeline_daily,
        recent_incidents=recent_incidents,
    )
