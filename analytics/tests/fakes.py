"""Scripted stand-ins for the model, so the agent loop is tested without calling the Claude API."""

from __future__ import annotations

from collections.abc import AsyncIterator
from typing import Any

from app.assistant.model import InvalidToolJson, TextDelta, Turn


def text(s: str) -> dict[str, Any]:
    return {"type": "text", "text": s}


def tool_use(id: str, name: str, **input: Any) -> dict[str, Any]:
    return {"type": "tool_use", "id": id, "name": name, "input": input}


def turn(*content: dict[str, Any], stop: str | None = None, usage: dict | None = None) -> Turn:
    has_tool = any(b["type"] == "tool_use" for b in content)
    return Turn(
        content=list(content),
        stop_reason=stop or ("tool_use" if has_tool else "end_turn"),
        usage=usage or {"input_tokens": 1000, "output_tokens": 100},
        model="claude-opus-5-5",
    )


class ScriptedModel:
    """Returns the scripted turns in order and records every request it was given."""

    name = "claude-opus-5-5"

    def __init__(self, *turns: Turn | Exception) -> None:
        self._turns = list(turns)
        self.requests: list[dict[str, Any]] = []

    async def stream_turn(self, **params: Any) -> AsyncIterator[TextDelta | Turn]:
        # Copy the message list: the agent keeps appending to the same one.
        self.requests.append({**params, "messages": list(params["messages"])})
        if not self._turns:
            raise AssertionError("model called more times than scripted")
        next_turn = self._turns.pop(0)
        if isinstance(next_turn, Exception):
            raise next_turn
        for block in next_turn.content:
            if block["type"] == "text":
                yield TextDelta(block["text"])
        yield next_turn


__all__ = ["InvalidToolJson", "ScriptedModel", "text", "tool_use", "turn"]
