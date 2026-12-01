"""In-process Server-Sent Events (SSE) pub-sub broker for live RF updates."""

from __future__ import annotations

import asyncio
import json
import threading
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from dataclasses import dataclass
from typing import Any


@dataclass
class _Subscriber:
    loop: asyncio.AbstractEventLoop
    queue: asyncio.Queue[str]


class RfEventBroker:
    """Thread-safe SSE broadcaster bridging sync ingest handlers to async `/events` streams."""

    def __init__(self, max_queue_size: int = 256) -> None:
        self._lock = threading.Lock()
        self._subscribers: set[int] = set()
        self._targets: dict[int, _Subscriber] = {}
        self._max_queue_size = max_queue_size

    @staticmethod
    def format_sse(event_type: str, data: dict[str, Any]) -> str:
        """Format a single Server-Sent Event frame (`event:` + `data:` + blank line)."""
        payload = json.dumps(data, default=str)
        return f"event: {event_type}\ndata: {payload}\n\n"

    @staticmethod
    def _enqueue(queue: asyncio.Queue[str], frame: str) -> None:
        # Drop the oldest buffered event if a slow browser falls behind so memory stays bounded.
        if queue.full():
            try:
                queue.get_nowait()
            except asyncio.QueueEmpty:
                pass
        queue.put_nowait(frame)

    def publish(self, event_type: str, data: dict[str, Any]) -> None:
        """Broadcast an SSE event to all currently connected browser tabs."""
        frame = self.format_sse(event_type, data)
        with self._lock:
            targets = list(self._targets.values())

        for sub in targets:
            try:
                sub.loop.call_soon_threadsafe(self._enqueue, sub.queue, frame)
            except RuntimeError:
                # Loop already closed during shutdown; subscriber cleanup removes it on exit.
                continue

    @asynccontextmanager
    async def subscribe(self) -> AsyncIterator[asyncio.Queue[str]]:
        """Register an async queue for the current SSE HTTP connection."""
        loop = asyncio.get_running_loop()
        queue: asyncio.Queue[str] = asyncio.Queue(maxsize=self._max_queue_size)
        sub_id = id(queue)
        with self._lock:
            self._subscribers.add(sub_id)
            self._targets[sub_id] = _Subscriber(loop=loop, queue=queue)
        try:
            yield queue
        finally:
            with self._lock:
                self._subscribers.discard(sub_id)
                self._targets.pop(sub_id, None)


rf_event_broker = RfEventBroker()
