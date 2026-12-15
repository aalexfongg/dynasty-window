"""Per-request cost from token usage, so every answer reports what it cost and the daily budget can
be enforced.

Prices are USD per million tokens (Claude API list prices, December 2026). Cache writes use the
5-minute rate (1.25x input); cache reads are billed at the model's cache-read price.
"""

from __future__ import annotations

from dataclasses import dataclass


@dataclass(frozen=True)
class Price:
    input: float
    output: float
    cache_read: float

    @property
    def cache_write(self) -> float:
        return self.input * 1.25


PRICES: dict[str, Price] = {
    "claude-opus-5-5": Price(input=4.00, output=20.00, cache_read=0.20),
    "claude-opus-5": Price(input=5.00, output=25.00, cache_read=0.50),
    "claude-opus-4-8": Price(input=5.00, output=25.00, cache_read=0.50),
    "claude-sonnet-5-5": Price(input=2.00, output=10.00, cache_read=0.10),
    "claude-sonnet-5": Price(input=2.00, output=10.00, cache_read=0.20),
    "claude-haiku-5-5": Price(input=0.10, output=0.50, cache_read=0.01),
}


@dataclass
class Usage:
    """Token counts summed over every model call that answered one question."""

    input_tokens: int = 0
    output_tokens: int = 0
    cache_creation_input_tokens: int = 0
    cache_read_input_tokens: int = 0
    model_calls: int = 0

    def add(self, usage: object) -> None:
        self.model_calls += 1
        for field in (
            "input_tokens",
            "output_tokens",
            "cache_creation_input_tokens",
            "cache_read_input_tokens",
        ):
            value = usage.get(field) if isinstance(usage, dict) else getattr(usage, field, None)
            setattr(self, field, getattr(self, field) + int(value or 0))

    def to_dict(self) -> dict[str, int]:
        return {
            "inputTokens": self.input_tokens,
            "outputTokens": self.output_tokens,
            "cacheWriteTokens": self.cache_creation_input_tokens,
            "cacheReadTokens": self.cache_read_input_tokens,
            "modelCalls": self.model_calls,
        }


def cost_usd(model: str, usage: Usage) -> float | None:
    """What the usage cost on `model`, or None for a model without a known price."""
    price = PRICES.get(model)
    if price is None:
        return None
    total = (
        usage.input_tokens * price.input
        + usage.output_tokens * price.output
        + usage.cache_creation_input_tokens * price.cache_write
        + usage.cache_read_input_tokens * price.cache_read
    )
    return round(total / 1_000_000, 6)
