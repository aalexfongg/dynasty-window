"""HTTP endpoints for the trade assistant: a status check and a streaming chat (server-sent
events).
"""

from __future__ import annotations

import json
import logging
from collections.abc import AsyncIterator
from typing import Annotated, Any, Literal

from fastapi import APIRouter, Depends, HTTPException, Request
from fastapi.responses import StreamingResponse
from pydantic import BaseModel, ConfigDict, Field

from .agent import Agent
from .config import Settings
from .league_api import HttpLeagueApi, LeagueApiError, LeagueData
from .limits import DailyBudget, RateLimiter
from .model import ClaudeModel, Model
from .tools import LeagueContext

log = logging.getLogger("assistant")
router = APIRouter(prefix="/assistant", tags=["Trade assistant"])


class AssistantService:
    """Everything a chat needs, built once per process."""

    def __init__(
        self, settings: Settings, model: Model | None = None, league: LeagueData | None = None
    ) -> None:
        self.settings = settings
        if model is None and settings.enabled:
            model = ClaudeModel(settings)
        self.model = model
        self.league = league or HttpLeagueApi(
            settings.league_api_url,
            settings.league_api_timeout_seconds,
            settings.league_cache_seconds,
        )
        self.limiter = RateLimiter(settings.rate_limit_requests, settings.rate_limit_window_seconds)
        self.budget = DailyBudget(settings.daily_budget_usd)

    @property
    def enabled(self) -> bool:
        return self.model is not None


def get_service(request: Request) -> AssistantService:
    service = getattr(request.app.state, "assistant", None)
    if service is None:
        service = request.app.state.assistant = AssistantService(Settings.from_env())
    return service


Service = Annotated[AssistantService, Depends(get_service)]


class ChatMessage(BaseModel):
    model_config = ConfigDict(extra="forbid")
    role: Literal["user", "assistant"]
    content: str = Field(min_length=1)


class ChatRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    leagueId: str = Field(pattern=r"^[A-Za-z0-9_-]{1,40}$")
    rosterId: int | None = None
    messages: list[ChatMessage] = Field(min_length=1, max_length=50)


@router.get("/status", summary="Whether the assistant is configured, and its limits")
def status(service: Service) -> dict[str, Any]:
    s = service.settings
    return {
        "enabled": service.enabled,
        "model": s.model if service.enabled else None,
        "rateLimit": {
            "requests": s.rate_limit_requests,
            "windowSeconds": s.rate_limit_window_seconds,
        },
    }


@router.post(
    "/chat",
    summary="Ask the trade assistant about one league; the answer streams as server-sent events",
    response_class=StreamingResponse,
)
async def chat(body: ChatRequest, request: Request, service: Service) -> StreamingResponse:
    if not service.enabled:
        raise HTTPException(503, "The trade assistant isn't set up on this server (no API key).")
    history = _trim(body.messages, service.settings)
    if not history or history[-1]["role"] != "user":
        raise HTTPException(422, "The last message must be from the user.")
    if service.budget.exhausted():
        raise HTTPException(
            429, "The assistant has reached today's usage cap. It resets at midnight UTC."
        )
    client = request.client.host if request.client else "unknown"
    retry_after = service.limiter.try_acquire(client)
    if retry_after is not None:
        raise HTTPException(
            429,
            f"You've asked a lot of questions. Try again in {int(retry_after // 60) + 1} min.",
            headers={"Retry-After": str(int(retry_after) + 1)},
        )

    league_name, team_name = await _names(service.league, body.leagueId, body.rosterId)
    ctx = LeagueContext(body.leagueId, body.rosterId, service.league)
    agent = Agent(service.model, service.settings)  # type: ignore[arg-type]

    async def events() -> AsyncIterator[str]:
        async for event in agent.run(history, ctx, league_name, team_name):
            if event["type"] in ("done", "error"):
                service.budget.record(event.get("costUsd"))
                log.info(
                    "assistant %s league=%s cost=%s tools=%s",
                    event["type"],
                    body.leagueId,
                    event.get("costUsd"),
                    [c["name"] for c in event.get("toolCalls", [])],
                )
            yield f"data: {json.dumps(event, separators=(',', ':'))}\n\n"

    return StreamingResponse(
        events(),
        media_type="text/event-stream",
        headers={"Cache-Control": "no-cache", "X-Accel-Buffering": "no"},
    )


def _trim(messages: list[ChatMessage], settings: Settings) -> list[dict[str, str]]:
    """Keeps the most recent messages, each cut to a maximum length, starting with a user message.

    The browser keeps the transcript and sends plain text only; earlier turns' tool calls aren't
    replayed, which
    keeps follow-up questions cheap (the model calls tools again when it needs fresh numbers).
    """
    recent = messages[-settings.max_history_messages :]
    while recent and recent[0].role != "user":
        recent = recent[1:]
    return [{"role": m.role, "content": m.content[: settings.max_message_chars]} for m in recent]


async def _names(
    league: LeagueData, league_id: str, roster_id: int | None
) -> tuple[str | None, str | None]:
    try:
        projection = await league.projection(league_id)
    except LeagueApiError:
        return None, None
    team = next((t for t in projection.get("teams", []) if t.get("rosterId") == roster_id), None)
    return projection.get("leagueName"), (team or {}).get("teamName")
