"""Two-way APRS Broadcast Messaging endpoints (`/api/v1/messages/*`) (B2, T3)."""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Annotated, Any, Literal

from fastapi import APIRouter, Depends, Query
from fastapi.responses import JSONResponse
from geoalchemy2 import Geometry
from pydantic import BaseModel, ConfigDict, Field
from sqlalchemy import cast, func, or_, select
from sqlalchemy.orm import Session

from app.core.errors import ApiError
from app.core.pagination import (
    ListParams,
    build_list_response,
    get_list_params,
    resolve_sort_column,
)
from app.core.security import require_auth
from app.db.models import (
    Message,
    MessageTransmissionAttempt,
    Responder,
    User,
)
from app.db.session import get_db
from app.radio.codecs.safer_tag import MAX_BODY_LENGTH
from app.services.rf_events import rf_event_broker
from app.services.rf_tx import transmit_quick_message

router = APIRouter(prefix="/api/v1/messages", tags=["Messages"])

MessageDirectionLiteral = Literal["incoming", "outgoing"]
TransmissionStatusLiteral = Literal[
    "received",
    "queued",
    "preparing",
    "sending",
    "audio_complete",
    "failed",
    "canceled",
]


class MessageAttemptOut(BaseModel):
    """Single audio TX attempt record (`1, 2, 3...`)."""

    model_config = ConfigDict(from_attributes=True)

    id: int
    message_id: uuid.UUID
    attempt_number: int
    status: str
    result_details: str | None
    attempted_at: datetime


class MessageOut(BaseModel):
    """Serialized incoming or outgoing APRS message."""

    id: uuid.UUID
    direction: str
    sender_responder_id: uuid.UUID | None
    sender_call_sign: str | None
    sender_is_registered: bool | None
    sender_is_active: bool | None
    sender_user_id: uuid.UUID | None
    sender_username: str | None
    body: str
    raw_tnc2: str | None
    decoded_payload: dict[str, Any] | None
    lat: float | None
    lng: float | None
    transmission_status: str
    attempt_count: int
    sent_at: datetime | None
    received_at: datetime | None
    created_at: datetime


class MessageDetailOut(MessageOut):
    """Message including full TX attempt history."""

    attempts: list[MessageAttemptOut]


class MessageListResponse(BaseModel):
    """Paginated messages list envelope."""

    data: list[MessageDetailOut]
    meta: dict[str, int]


class MessageCreateRequest(BaseModel):
    """Compose & transmit an outgoing APRS Quick Message (`<= 175` chars)."""

    body: str = Field(min_length=1, max_length=MAX_BODY_LENGTH)
    use_gps: bool = True
    lat: float | None = Field(default=None, ge=-90.0, le=90.0)
    lng: float | None = Field(default=None, ge=-180.0, le=180.0)


class MessageTxResponse(BaseModel):
    """Response returned after composing or resending an outgoing APRS broadcast."""

    message: MessageDetailOut
    audio_wav_base64: str | None
    rf_gateway_offline: bool


def _message_select_statement():
    attempt_counts = (
        select(
            MessageTransmissionAttempt.message_id,
            func.count(MessageTransmissionAttempt.id).label("attempt_count"),
        )
        .group_by(MessageTransmissionAttempt.message_id)
        .subquery("attempt_counts")
    )
    return (
        select(
            Message,
            Responder.call_sign.label("sender_call_sign"),
            Responder.is_registered.label("sender_is_registered"),
            Responder.is_active.label("sender_is_active"),
            User.username.label("sender_username"),
            func.ST_Y(cast(Message.location, Geometry)).label("lat"),
            func.ST_X(cast(Message.location, Geometry)).label("lng"),
            func.coalesce(attempt_counts.c.attempt_count, 0).label("attempt_count"),
        )
        .outerjoin(Responder, Message.sender_responder_id == Responder.id)
        .outerjoin(User, Message.sender_user_id == User.id)
        .outerjoin(attempt_counts, Message.id == attempt_counts.c.message_id)
    )


def _row_to_message_out(row: Any) -> MessageOut:
    msg: Message = row["Message"]
    return MessageOut(
        id=msg.id,
        direction=msg.direction,
        sender_responder_id=msg.sender_responder_id,
        sender_call_sign=row["sender_call_sign"],
        sender_is_registered=row["sender_is_registered"],
        sender_is_active=row["sender_is_active"],
        sender_user_id=msg.sender_user_id,
        sender_username=row["sender_username"],
        body=msg.body,
        raw_tnc2=msg.raw_tnc2,
        decoded_payload=msg.decoded_payload,
        lat=float(row["lat"]) if row["lat"] is not None else None,
        lng=float(row["lng"]) if row["lng"] is not None else None,
        transmission_status=msg.transmission_status,
        attempt_count=int(row["attempt_count"] or 0),
        sent_at=msg.sent_at,
        received_at=msg.received_at,
        created_at=msg.created_at,
    )


def _fetch_message_detail(db: Session, message_id: uuid.UUID) -> MessageDetailOut:
    row = (
        db.execute(_message_select_statement().where(Message.id == message_id))
        .mappings()
        .first()
    )
    if row is None:
        raise ApiError(404, "NOT_FOUND", "Message not found.")
    return _with_attempts(db, [row])[0]


def _with_attempts(db: Session, rows: list[Any]) -> list[MessageDetailOut]:
    """Attach TX attempt history to each row, using one query for the whole page."""
    messages = [_row_to_message_out(row) for row in rows]
    grouped: dict[uuid.UUID, list[MessageAttemptOut]] = {m.id: [] for m in messages}
    for attempt in db.scalars(
        select(MessageTransmissionAttempt)
        .where(MessageTransmissionAttempt.message_id.in_(list(grouped)))
        .order_by(MessageTransmissionAttempt.attempt_number.asc())
    ):
        grouped[attempt.message_id].append(MessageAttemptOut.model_validate(attempt))
    return [MessageDetailOut(**m.model_dump(), attempts=grouped[m.id]) for m in messages]


@router.get("", response_model=MessageListResponse)
def list_messages(
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
    params: Annotated[ListParams, Depends(get_list_params)],
    direction: Annotated[MessageDirectionLiteral | None, Query()] = None,
    transmission_status: Annotated[TransmissionStatusLiteral | None, Query()] = None,
    sender_responder_id: Annotated[uuid.UUID | None, Query()] = None,
    date_from: Annotated[datetime | None, Query()] = None,
    date_to: Annotated[datetime | None, Query()] = None,
    exclude_kind: Annotated[
        str | None,
        Query(
            max_length=100,
            description=(
                "Comma-separated packet kinds to leave out "
                "(`beacon`, `quick_message`, `incident_report`), e.g. `beacon,incident_report`."
            ),
        ),
    ] = None,
) -> dict[str, Any]:
    """List incoming and outgoing APRS messages with filtering, search, and sorting."""
    filters = []
    kinds = [k.strip() for k in (exclude_kind or "").split(",") if k.strip()]
    if kinds:
        # Rows with no stored kind must stay visible, so test for NULL explicitly.
        kind_col = Message.decoded_payload["kind"].astext
        filters.append(or_(kind_col.is_(None), kind_col.notin_(kinds)))
    if direction is not None:
        filters.append(Message.direction == direction)
    if transmission_status is not None:
        filters.append(Message.transmission_status == transmission_status)
    if sender_responder_id is not None:
        filters.append(Message.sender_responder_id == sender_responder_id)
    if date_from is not None:
        filters.append(Message.created_at >= date_from)
    if date_to is not None:
        filters.append(Message.created_at <= date_to)
    if params.q:
        pattern = f"%{params.q}%"
        filters.append(or_(Message.body.ilike(pattern), Message.raw_tnc2.ilike(pattern)))

    total = int(db.scalar(select(func.count()).select_from(Message).where(*filters)) or 0)
    order_expr = resolve_sort_column(
        params.sort,
        {
            "created_at": Message.created_at,
            "sent_at": Message.sent_at,
            "received_at": Message.received_at,
            "transmission_status": Message.transmission_status,
        },
        Message.created_at.desc(),
    )

    rows = (
        db.execute(
            _message_select_statement()
            .where(*filters)
            .order_by(order_expr)
            .offset(params.offset)
            .limit(params.limit)
        )
        .mappings()
        .all()
    )
    data = [m.model_dump(mode="json") for m in _with_attempts(db, rows)]
    return build_list_response(data, total=total, page=params.page, limit=params.limit)


@router.get("/{message_id}", response_model=MessageDetailOut)
def get_message(
    message_id: uuid.UUID,
    _user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> MessageDetailOut:
    """Fetch a single message along with its transmission attempt history."""
    return _fetch_message_detail(db, message_id)


@router.post("", response_model=MessageTxResponse, status_code=201)
def create_and_send_message(
    payload: MessageCreateRequest,
    user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> JSONResponse:
    """Compose an APRS Quick Message, modulate AFSK WAV, or queue safely if gateway offline."""
    if (payload.lat is None) != (payload.lng is None):
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "Both lat and lng must be provided together.",
            details=[{"field": "lat", "message": "Provide both lat and lng or neither."}],
        )

    tx_result = transmit_quick_message(
        db,
        sender_user=user,
        body=payload.body,
        lat=payload.lat,
        lng=payload.lng,
        use_gps=payload.use_gps,
    )
    db.commit()

    detail = _fetch_message_detail(db, tx_result.message.id)
    rf_event_broker.publish(
        "message_tx",
        {
            "message_id": str(detail.id),
            "transmission_status": detail.transmission_status,
            "body": detail.body,
        },
    )

    response_body = MessageTxResponse(
        message=detail,
        audio_wav_base64=tx_result.audio_wav_base64,
        rf_gateway_offline=tx_result.rf_gateway_offline,
    )
    return JSONResponse(
        status_code=201,
        content=response_body.model_dump(mode="json"),
        headers={"Location": f"/api/v1/messages/{detail.id}"},
    )


@router.post("/{message_id}/resend", response_model=MessageTxResponse)
def resend_message(
    message_id: uuid.UUID,
    user: Annotated[User, Depends(require_auth)],
    db: Annotated[Session, Depends(get_db)],
) -> MessageTxResponse:
    """Re-transmit a queued, failed, or previously sent outgoing APRS broadcast."""
    row = (
        db.execute(_message_select_statement().where(Message.id == message_id))
        .mappings()
        .first()
    )
    if row is None:
        raise ApiError(404, "NOT_FOUND", "Message not found.")

    message: Message = row["Message"]
    if message.direction != "outgoing":
        raise ApiError(
            422,
            "VALIDATION_ERROR",
            "Only outgoing messages can be retransmitted.",
        )

    # Preserve original GPS coordinates if present; otherwise keep `:ALL` no-GPS mode.
    lat = float(row["lat"]) if row["lat"] is not None else None
    lng = float(row["lng"]) if row["lng"] is not None else None
    has_gps = lat is not None and lng is not None

    tx_result = transmit_quick_message(
        db,
        sender_user=user,
        body=message.body,
        lat=lat,
        lng=lng,
        use_gps=has_gps,
        existing_message=message,
    )
    db.commit()

    detail = _fetch_message_detail(db, message.id)
    rf_event_broker.publish(
        "message_tx",
        {
            "message_id": str(detail.id),
            "transmission_status": detail.transmission_status,
            "body": detail.body,
        },
    )

    return MessageTxResponse(
        message=detail,
        audio_wav_base64=tx_result.audio_wav_base64,
        rf_gateway_offline=tx_result.rf_gateway_offline,
    )
