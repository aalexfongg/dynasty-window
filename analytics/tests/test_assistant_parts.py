import asyncio
from datetime import date

from app.assistant.config import Settings
from app.assistant.evals import CASES, Case, Trace, grade, load_cases, trace_from_events
from app.assistant.limits import DailyBudget, RateLimiter
from app.assistant.model import FALLBACK_BETA, ClaudeModel, TextDelta, Turn
from app.assistant.pricing import Usage, cost_usd
from app.assistant.tools import TOOLS


def test_cost_counts_cache_reads_and_writes_at_their_own_rates():
    usage = Usage()
    usage.add(
        {
            "input_tokens": 1000,
            "output_tokens": 500,
            "cache_creation_input_tokens": 2000,
            "cache_read_input_tokens": 10000,
        }
    )
    # 1000*$4 + 500*$20 + 2000*$5 + 10000*$0.20, per million tokens
    assert cost_usd("claude-opus-5-5", usage) == 0.026
    assert cost_usd("claude-haiku-5-5", usage) < 0.001
    assert cost_usd("some-future-model", usage) is None


def test_rate_limiter_slides():
    now = [0.0]
    limiter = RateLimiter(2, 60, clock=lambda: now[0])
    assert limiter.try_acquire("a") is None
    assert limiter.try_acquire("a") is None
    assert limiter.try_acquire("a") == 60
    assert limiter.try_acquire("b") is None, "limits are per client"
    now[0] = 61
    assert limiter.try_acquire("a") is None


def test_daily_budget_resets_each_day():
    day = [date(2026, 12, 15)]
    budget = DailyBudget(1.0, today=lambda: day[0])
    budget.record(0.6)
    assert not budget.exhausted()
    budget.record(0.5)
    assert budget.exhausted()
    day[0] = date(2026, 12, 16)
    assert not budget.exhausted() and budget.spent_usd == 0
    assert not DailyBudget(0).exhausted(), "0 turns the cap off"


def test_settings_come_from_the_environment(monkeypatch):
    monkeypatch.delenv("ANTHROPIC_API_KEY", raising=False)
    assert Settings.from_env().enabled is False
    monkeypatch.setenv("ANTHROPIC_API_KEY", "test")
    monkeypatch.setenv("ASSISTANT_MODEL", "claude-haiku-5-5")
    monkeypatch.setenv("LEAGUE_API_URL", "http://api:8080/")
    s = Settings.from_env()
    assert s.enabled and s.model == "claude-haiku-5-5" and s.league_api_url == "http://api:8080"


class _FakeStream:
    def __init__(self, final):
        self._final = final

    async def __aenter__(self):
        return self

    async def __aexit__(self, *exc):
        return False

    def __aiter__(self):
        async def gen():
            yield type("E", (), {"type": "text", "text": "Hi"})()
            yield type("E", (), {"type": "content_block_stop"})()

        return gen()

    async def get_final_message(self):
        return self._final


class _FakeSdk:
    def __init__(self, final):
        self.calls = []
        outer = self

        class Messages:
            def stream(self, **params):
                outer.calls.append(params)
                return _FakeStream(final)

        self.beta = type("Beta", (), {"messages": Messages()})()


def test_claude_model_request_shape():
    final = type(
        "M", (), {"content": [], "stop_reason": "end_turn", "usage": {}, "model": "claude-opus-5-5"}
    )()
    sdk = _FakeSdk(final)
    model = ClaudeModel(Settings(api_key_set=True), client=sdk)

    async def collect(tools_allowed):
        return [
            x
            async for x in model.stream_turn(
                system=[], messages=[], tools=TOOLS, tools_allowed=tools_allowed
            )
        ]

    items = asyncio.run(collect(True))
    assert isinstance(items[0], TextDelta) and isinstance(items[-1], Turn)
    params = sdk.calls[0]
    assert params["model"] == "claude-opus-5-5"
    assert params["output_config"] == {"effort": "low"}
    assert params["fallbacks"] == "default" and params["betas"] == [FALLBACK_BETA]
    assert params["cache_control"] == {"type": "ephemeral"}
    assert "thinking" not in params, "Opus 5.5 always thinks adaptively; effort controls depth"
    assert "tool_choice" not in params
    asyncio.run(collect(False))
    assert sdk.calls[1]["tool_choice"] == {"type": "none"}


def test_eval_cases_load_and_reference_real_tools():
    cases = load_cases(CASES)
    assert len(cases) >= 8
    assert len({c.id for c in cases}) == len(cases)
    names = {t["name"] for t in TOOLS}
    for c in cases:
        used = set(c.tools_required) | set(c.tools_any) | set(c.tools_forbidden) | set(c.tool_args)
        assert used <= names, c.id


def test_grader_passes_a_good_trace_and_explains_failures():
    case = Case(
        id="x",
        question="Who should I trade Rhamondre Stevenson to?",
        tools_required=["trade_ideas"],
        tool_args={"trade_ideas": {"player": "stevenson"}},
        answer_any=["Team 10"],
        answer_none=["Team 99"],
        max_tool_calls=2,
    )
    events = [
        {"type": "tool_call", "id": "t", "name": "trade_ideas", "input": {"player": "Rhamondre"}},
        {"type": "tool_call", "id": "u", "name": "trade_ideas", "input": {"player": "Stevenson"}},
        {"type": "text", "text": "Send him to Team 10."},
        {"type": "done", "costUsd": 0.01},
    ]
    trace = trace_from_events(events)
    assert grade(case, trace) == []
    assert trace.cost_usd == 0.01

    bad = Trace(answer="Team 99 wants him", tool_calls=[{"name": "find_players", "input": {}}] * 3)
    failures = grade(case, bad)
    assert any("didn't call trade_ideas" in f for f in failures)
    assert any("Team 10" in f for f in failures)
    assert any("Team 99" in f for f in failures)
    assert any("more than 2" in f for f in failures)
    assert grade(case, Trace(answer="", tool_calls=[], error="boom"))[0] == (
        "ended with an error: boom"
    )
