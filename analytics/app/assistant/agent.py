"""The agent loop: ask the model, run the tools it calls, feed results back, repeat until it
answers.

A hand-written loop rather than the SDK's tool runner, because it streams text and tool activity to
the browser as they happen, caps model calls per question (the main cost control), and records
every tool call for evals.
"""

from __future__ import annotations

import asyncio
from collections.abc import AsyncIterator
from typing import Any

import anthropic

from .config import Settings
from .model import InvalidToolJson, Model, TextDelta, Turn
from .pricing import Usage, cost_usd
from .prompts import SYSTEM_PROMPT, chat_context
from .tools import TOOLS, LeagueContext, run_tool

MAX_JSON_RETRIES = 2
MAX_PAUSE_RESUMES = 3
REFUSAL_TEXT = "Sorry, I can't help with that one. Ask me about your league, your roster or trades."
BUDGET_NOTE = (
    "You've used all your tool calls for this question. Answer now with what you've found, and "
    "say briefly if something is missing."
)

Event = dict[str, Any]


def _get(block: Any, key: str) -> Any:
    return block.get(key) if isinstance(block, dict) else getattr(block, key, None)


class Agent:
    def __init__(self, model: Model, settings: Settings) -> None:
        self._model = model
        self._settings = settings

    async def run(
        self,
        history: list[dict[str, Any]],
        ctx: LeagueContext,
        league_name: str | None = None,
        team_name: str | None = None,
    ) -> AsyncIterator[Event]:
        """Answers the last user message in `history`. Yields events for the browser, ending with
        done or error.

        Events: {"type": "text", "text"}, {"type": "tool_call", "id", "name", "input"},
        {"type": "tool_result", "id", "name", "ok", "summary"}, {"type": "done", ...}, {"type":
        "error", "message"}.
        """
        system = [
            {"type": "text", "text": SYSTEM_PROMPT, "cache_control": {"type": "ephemeral"}},
            {
                "type": "text",
                "text": chat_context(league_name, ctx.league_id, team_name, ctx.roster_id),
            },
        ]
        messages: list[dict[str, Any]] = [dict(m) for m in history]
        usage = Usage()
        served_by = self._model.name
        tool_calls: list[dict[str, Any]] = []
        calls = json_retries = pauses = 0
        wrote_text = False

        while True:
            tools_allowed = calls < self._settings.max_model_calls - 1
            turn: Turn | None = None
            started_text = False
            try:
                async for item in self._model.stream_turn(
                    system=system, messages=messages, tools=TOOLS, tools_allowed=tools_allowed
                ):
                    if isinstance(item, TextDelta):
                        text = item.text
                        if not started_text and wrote_text:
                            text = "\n\n" + text.lstrip()
                        started_text = wrote_text = True
                        yield {"type": "text", "text": text}
                    else:
                        turn = item
            except InvalidToolJson:
                json_retries += 1
                if json_retries > MAX_JSON_RETRIES:
                    yield _error(
                        served_by,
                        usage,
                        "The assistant got confused calling its tools. Try asking again.",
                    )
                    return
                continue
            except anthropic.RateLimitError:
                yield _error(
                    served_by, usage, "The assistant is busy right now. Try again in a minute."
                )
                return
            except anthropic.AuthenticationError:
                yield _error(
                    served_by,
                    usage,
                    "The assistant isn't configured correctly (the API key was rejected).",
                )
                return
            except (anthropic.APIStatusError, anthropic.APIConnectionError):
                yield _error(
                    served_by,
                    usage,
                    "The assistant's model is unavailable right now. Try again in a minute.",
                )
                return
            if turn is None:
                yield _error(served_by, usage, "The assistant's model returned nothing. Try again.")
                return

            calls += 1
            json_retries = 0
            usage.add(turn.usage)
            served_by = turn.model or served_by

            if turn.stop_reason == "refusal":
                yield {"type": "text", "text": ("\n\n" if wrote_text else "") + REFUSAL_TEXT}
                break
            if turn.stop_reason == "pause_turn" and pauses < MAX_PAUSE_RESUMES:
                pauses += 1
                messages.append({"role": "assistant", "content": turn.content})
                continue

            tool_uses = [b for b in turn.content if _get(b, "type") == "tool_use"]
            if not tool_uses:
                break
            if turn.stop_reason == "max_tokens":
                # A tool input cut off at max_tokens can still parse; never run it.
                yield _error(served_by, usage, "The answer ran too long. Try a narrower question.")
                return

            messages.append({"role": "assistant", "content": turn.content})
            for b in tool_uses:
                call = {"id": _get(b, "id"), "name": _get(b, "name"), "input": _get(b, "input")}
                tool_calls.append({"name": call["name"], "input": call["input"]})
                yield {"type": "tool_call", **call}
            outcomes = await asyncio.gather(
                *(run_tool(_get(b, "name"), _get(b, "input"), ctx) for b in tool_uses)
            )
            results: list[dict[str, Any]] = []
            for b, outcome in zip(tool_uses, outcomes, strict=True):
                yield {
                    "type": "tool_result",
                    "id": _get(b, "id"),
                    "name": _get(b, "name"),
                    "ok": outcome.ok,
                    "summary": outcome.summary,
                }
                results.append(
                    {
                        "type": "tool_result",
                        "tool_use_id": _get(b, "id"),
                        "content": outcome.content,
                        **({} if outcome.ok else {"is_error": True}),
                    }
                )
            if calls >= self._settings.max_model_calls - 1:
                results.append({"type": "text", "text": BUDGET_NOTE})
            # All results go back in one message, which keeps parallel tool calls working.
            messages.append({"role": "user", "content": results})

        yield {
            "type": "done",
            "model": served_by,
            "usage": usage.to_dict(),
            "costUsd": cost_usd(served_by, usage),
            "toolCalls": tool_calls,
        }


def _error(model: str, usage: Usage, message: str) -> Event:
    # Carries the cost so far, so a failed answer still counts against the daily budget.
    return {"type": "error", "message": message, "costUsd": cost_usd(model, usage)}
