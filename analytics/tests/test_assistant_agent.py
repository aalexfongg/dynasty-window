import asyncio

import anthropic
import httpx

from app.assistant.agent import BUDGET_NOTE, REFUSAL_TEXT, Agent
from app.assistant.config import Settings
from app.assistant.evals import FixtureLeague
from tests.fakes import InvalidToolJson, ScriptedModel, text, tool_use, turn

SETTINGS = Settings(api_key_set=True, max_model_calls=4)
league = FixtureLeague()


def run(model, question="Who should I trade Rhamondre Stevenson to?", roster_id=1):
    agent = Agent(model, SETTINGS)
    history = [{"role": "user", "content": question}]

    async def collect():
        return [e async for e in agent.run(history, league.context(roster_id), "League", "Team 1")]

    return asyncio.run(collect())


def test_runs_parallel_tools_then_answers():
    model = ScriptedModel(
        turn(
            text("Let me check."),
            tool_use("t1", "find_players", query="Rhamondre Stevenson"),
            tool_use("t2", "trade_ideas", player="Stevenson"),
        ),
        turn(text("Trade him to Team 10.")),
    )
    events = run(model)
    types = [e["type"] for e in events]
    assert types == ["text", "tool_call", "tool_call", "tool_result", "tool_result", "text", "done"]
    assert events[5]["text"] == "\n\nTrade him to Team 10.", "turns are separated by a paragraph"
    assert all(e["ok"] for e in events if e["type"] == "tool_result")

    # Both results go back in one user message, matched to their tool_use IDs.
    second = model.requests[1]["messages"]
    assert [m["role"] for m in second] == ["user", "assistant", "user"]
    results = second[2]["content"]
    assert [r["tool_use_id"] for r in results] == ["t1", "t2"]
    assert '"matching":0' not in results[1]["content"]

    done = events[-1]
    assert done["usage"]["modelCalls"] == 2
    assert done["usage"]["inputTokens"] == 2000
    assert done["costUsd"] == round((2000 * 4 + 200 * 20) / 1e6, 6)
    assert [c["name"] for c in done["toolCalls"]] == ["find_players", "trade_ideas"]


def test_system_prompt_is_cached_and_names_the_league():
    model = ScriptedModel(turn(text("Hi.")))
    run(model)
    system = model.requests[0]["system"]
    assert system[0]["cache_control"] == {"type": "ephemeral"}
    assert "Ground every claim in tool results" in system[0]["text"]
    assert system[1]["text"] == 'This chat is about "League" (Sleeper league ' + (
        f'{league.league_id}). The user manages "Team 1" (roster 1).'
    )
    assert "cache_control" not in system[1], "the per-chat part stays out of the cached prefix"


def test_tool_errors_are_flagged_for_the_model():
    model = ScriptedModel(
        turn(tool_use("t1", "trade_ideas", position="K")),
        turn(text("Sorry.")),
    )
    events = run(model)
    result = next(e for e in events if e["type"] == "tool_result")
    assert result["ok"] is False
    sent = model.requests[1]["messages"][2]["content"][0]
    assert sent["is_error"] is True


def test_stops_offering_tools_at_the_call_cap():
    looping = [turn(tool_use(f"t{i}", "league_overview")) for i in range(3)]
    model = ScriptedModel(*looping, turn(text("Here's what I found.")))
    events = run(model)
    assert [r["tools_allowed"] for r in model.requests] == [True, True, True, False]
    last_results = model.requests[3]["messages"][-1]["content"]
    assert last_results[-1] == {"type": "text", "text": BUDGET_NOTE}
    assert events[-1]["type"] == "done" and events[-1]["usage"]["modelCalls"] == 4


def test_refusal_ends_with_a_friendly_message():
    events = run(ScriptedModel(turn(stop="refusal")))
    assert events[0] == {"type": "text", "text": REFUSAL_TEXT}
    assert events[-1]["type"] == "done"


def test_truncated_tool_call_is_not_run():
    events = run(ScriptedModel(turn(tool_use("t1", "trade_ideas"), stop="max_tokens")))
    assert [e["type"] for e in events] == ["error"]
    assert "too long" in events[0]["message"]
    assert events[0]["costUsd"] > 0, "the call that ran still counts toward the budget"


def test_unparseable_tool_json_is_retried():
    model = ScriptedModel(InvalidToolJson("bad"), turn(text("Done.")))
    events = run(model)
    assert events[-1]["type"] == "done" and len(model.requests) == 2

    model = ScriptedModel(*[InvalidToolJson("bad")] * 3)
    assert run(model)[-1]["type"] == "error"


def test_api_errors_become_error_events():
    request = httpx.Request("POST", "https://api.anthropic.com/v1/messages")
    overloaded = anthropic.RateLimitError(
        "slow down", response=httpx.Response(429, request=request), body=None
    )
    events = run(ScriptedModel(overloaded))
    assert events == [
        {
            "type": "error",
            "message": "The assistant is busy right now. Try again in a minute.",
            "costUsd": 0.0,
        }
    ]
