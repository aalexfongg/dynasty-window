"""The model behind the assistant, behind a small interface so tests and evals can script it.

The real implementation streams from the Claude API with the Anthropic SDK: adaptive thinking at
low effort (chat answers rarely need deep reasoning), prompt caching for the fixed prefix, and
server-side refusal fallback.
"""

from __future__ import annotations

from collections.abc import AsyncIterator
from dataclasses import dataclass, field
from typing import Any, Protocol

import anthropic

from .config import Settings

FALLBACK_BETA = "server-side-fallback-2026-07-01"


@dataclass
class Turn:
    """One complete model response."""

    content: list[Any]
    stop_reason: str | None
    usage: Any
    model: str
    extra: dict[str, Any] = field(default_factory=dict)


@dataclass
class TextDelta:
    text: str


class InvalidToolJson(Exception):
    """The model emitted tool input the SDK couldn't parse at all; the turn should be retried."""


class Model(Protocol):
    name: str

    def stream_turn(
        self,
        *,
        system: list[dict[str, Any]],
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]],
        tools_allowed: bool,
    ) -> AsyncIterator[TextDelta | Turn]:
        """Yields text as it streams, then the complete Turn last."""
        ...


class ClaudeModel:
    def __init__(self, settings: Settings, client: anthropic.AsyncAnthropic | None = None) -> None:
        self.name = settings.model
        self._settings = settings
        # The SDK reads ANTHROPIC_API_KEY. Two retries with backoff cover transient 429/5xx
        # responses.
        self._client = client or anthropic.AsyncAnthropic(max_retries=2, timeout=60.0)

    async def stream_turn(
        self,
        *,
        system: list[dict[str, Any]],
        messages: list[dict[str, Any]],
        tools: list[dict[str, Any]],
        tools_allowed: bool,
    ) -> AsyncIterator[TextDelta | Turn]:
        params: dict[str, Any] = {
            "model": self.name,
            "max_tokens": self._settings.max_tokens,
            "system": system,
            "messages": messages,
            "tools": tools,
            "output_config": {"effort": self._settings.effort},
            # Caches the conversation so far, so each tool round re-reads earlier rounds at a tenth
            # of the price.
            "cache_control": {"type": "ephemeral"},
            # On a policy decline, the API re-runs the request on a fallback model instead of
            # stopping.
            "betas": [FALLBACK_BETA],
            "fallbacks": "default",
        }
        if not tools_allowed:
            params["tool_choice"] = {"type": "none"}
        try:
            async with self._client.beta.messages.stream(**params) as stream:
                async for event in stream:
                    if event.type == "text":
                        yield TextDelta(event.text)
                final = await stream.get_final_message()
        except ValueError as e:
            # Raised by the stream for tool input JSON it can't parse; API errors are not
            # ValueErrors.
            raise InvalidToolJson(str(e)) from e
        yield Turn(
            content=list(final.content),
            stop_reason=final.stop_reason,
            usage=final.usage,
            model=final.model,
        )
