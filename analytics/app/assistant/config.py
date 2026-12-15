"""Assistant settings, read from environment variables so nothing deployment-specific is
hard-coded.
"""

from __future__ import annotations

import os
from dataclasses import dataclass


def _int(name: str, default: int) -> int:
    raw = os.environ.get(name, "").strip()
    return int(raw) if raw else default


def _float(name: str, default: float) -> float:
    raw = os.environ.get(name, "").strip()
    return float(raw) if raw else default


@dataclass(frozen=True)
class Settings:
    """Everything the assistant needs to run.

    The assistant is enabled only when ANTHROPIC_API_KEY is set. Without it, the rest of the app
    runs as usual
    and the chat endpoint answers 503, so the MVP never depends on a paid API.
    """

    api_key_set: bool
    model: str = "claude-opus-5-5"
    effort: str = "low"
    max_tokens: int = 4096
    max_model_calls: int = 6
    max_history_messages: int = 12
    max_message_chars: int = 2000
    rate_limit_requests: int = 10
    rate_limit_window_seconds: int = 600
    daily_budget_usd: float = 2.0
    league_api_url: str = "http://localhost:8080"
    league_api_timeout_seconds: float = 30.0
    league_cache_seconds: int = 120

    @property
    def enabled(self) -> bool:
        return self.api_key_set

    @classmethod
    def from_env(cls) -> Settings:
        return cls(
            api_key_set=bool(os.environ.get("ANTHROPIC_API_KEY", "").strip()),
            model=os.environ.get("ASSISTANT_MODEL", "").strip() or cls.model,
            effort=os.environ.get("ASSISTANT_EFFORT", "").strip() or cls.effort,
            max_tokens=_int("ASSISTANT_MAX_TOKENS", cls.max_tokens),
            max_model_calls=_int("ASSISTANT_MAX_MODEL_CALLS", cls.max_model_calls),
            max_history_messages=_int("ASSISTANT_MAX_HISTORY_MESSAGES", cls.max_history_messages),
            max_message_chars=_int("ASSISTANT_MAX_MESSAGE_CHARS", cls.max_message_chars),
            rate_limit_requests=_int("ASSISTANT_RATE_LIMIT_REQUESTS", cls.rate_limit_requests),
            rate_limit_window_seconds=_int(
                "ASSISTANT_RATE_LIMIT_WINDOW_SECONDS", cls.rate_limit_window_seconds
            ),
            daily_budget_usd=_float("ASSISTANT_DAILY_BUDGET_USD", cls.daily_budget_usd),
            league_api_url=(
                os.environ.get("LEAGUE_API_URL", "").strip() or cls.league_api_url
            ).rstrip("/"),
            league_api_timeout_seconds=_float(
                "LEAGUE_API_TIMEOUT_SECONDS", cls.league_api_timeout_seconds
            ),
            league_cache_seconds=_int("LEAGUE_CACHE_SECONDS", cls.league_cache_seconds),
        )
