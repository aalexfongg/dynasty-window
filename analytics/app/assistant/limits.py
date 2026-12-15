"""Cost guards: a per-client rate limit and a daily spending cap.

Both are in memory, so they apply per service instance. That's enough for one container or a few
Lambda instances; a shared store (Redis, DynamoDB) would make them exact across many.
"""

from __future__ import annotations

import time
from collections import deque
from collections.abc import Callable
from datetime import UTC, date, datetime


class RateLimiter:
    """At most `limit` requests per `window_seconds` per key (sliding window)."""

    def __init__(
        self, limit: int, window_seconds: int, clock: Callable[[], float] = time.monotonic
    ) -> None:
        self._limit = limit
        self._window = window_seconds
        self._clock = clock
        self._hits: dict[str, deque[float]] = {}

    def try_acquire(self, key: str) -> float | None:
        """Records a request and returns None, or returns seconds until the key may try again."""
        now = self._clock()
        hits = self._hits.setdefault(key, deque())
        while hits and now - hits[0] >= self._window:
            hits.popleft()
        if len(hits) >= self._limit:
            return self._window - (now - hits[0])
        hits.append(now)
        if len(self._hits) > 10_000:
            self._hits = {k: v for k, v in self._hits.items() if v and now - v[-1] < self._window}
        return None


class DailyBudget:
    """Stops new chats once today's (UTC) estimated spend reaches the cap. A cap of 0 or less
    disables it."""

    def __init__(self, cap_usd: float, today: Callable[[], date] | None = None) -> None:
        self._cap = cap_usd
        self._today = today or (lambda: datetime.now(UTC).date())
        self._day = self._today()
        self._spent = 0.0

    def _roll(self) -> None:
        if self._today() != self._day:
            self._day = self._today()
            self._spent = 0.0

    @property
    def spent_usd(self) -> float:
        self._roll()
        return self._spent

    def exhausted(self) -> bool:
        return self._cap > 0 and self.spent_usd >= self._cap

    def record(self, cost_usd: float | None) -> None:
        self._roll()
        self._spent += cost_usd or 0.0
