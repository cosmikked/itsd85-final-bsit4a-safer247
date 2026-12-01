"""In-memory sliding-window login rate limiter returning HTTP 429 (Q4)."""

from __future__ import annotations

import math
import threading
import time
from collections import defaultdict, deque

from app.core.errors import ApiError


class LoginRateLimiter:
    """Thread-safe sliding-window limiter keyed by client IP and/or username."""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._attempts: dict[str, deque[float]] = defaultdict(deque)

    def _prune(self, bucket: deque[float], cutoff: float) -> None:
        while bucket and bucket[0] <= cutoff:
            bucket.popleft()

    def check_allowed(self, key: str, max_attempts: int, window_seconds: int) -> None:
        """Raise HTTP 429 if failures in the active window meet or exceed `max_attempts`."""
        now = time.monotonic()
        cutoff = now - window_seconds
        with self._lock:
            bucket = self._attempts[key]
            self._prune(bucket, cutoff)
            if len(bucket) >= max_attempts:
                retry_after = max(1, math.ceil(bucket[0] + window_seconds - now))
                raise ApiError(
                    429,
                    "TOO_MANY_REQUESTS",
                    "Too many failed login attempts. Please try again later.",
                    headers={"Retry-After": str(retry_after)},
                )

    def record_failure(self, key: str, window_seconds: int) -> None:
        """Record a failed login timestamp within the active window."""
        now = time.monotonic()
        cutoff = now - window_seconds
        with self._lock:
            bucket = self._attempts[key]
            self._prune(bucket, cutoff)
            bucket.append(now)

    def reset(self, key: str) -> None:
        """Clear recorded failures for a key after a successful login."""
        with self._lock:
            self._attempts.pop(key, None)

    def clear_all(self) -> None:
        """Clear all tracked buckets (intended for unit test isolation)."""
        with self._lock:
            self._attempts.clear()


login_rate_limiter = LoginRateLimiter()
