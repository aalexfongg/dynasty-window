"""Eval harness: example questions with checks on the tools the agent calls and on its answer.

Cases live in evals/cases.json. They run against the recorded fixture league (the same responses
the frontend tests use), so results are repeatable and need no Java API. `evals/run_evals.py` runs
them on the real model; the unit tests run the grader on scripted traces.
"""

from __future__ import annotations

import json
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

from .tools import LeagueContext

ROOT = Path(__file__).resolve().parents[2]
FIXTURES = ROOT.parent / "web" / "src" / "test" / "fixtures"
CASES = ROOT / "evals" / "cases.json"


class FixtureLeague:
    """LeagueData from the recorded fixture league: 12 teams, the user is Team 1 (roster 1)."""

    ROSTER_ID = 1

    def __init__(self, fixtures: Path = FIXTURES) -> None:
        self._projection = json.loads((fixtures / "projection.json").read_text())
        self._trades = json.loads((fixtures / "trades.json").read_text())
        self.league_id = self._projection["leagueId"]

    async def projection(self, league_id: str) -> dict[str, Any]:
        return self._projection

    async def trades(self, league_id: str, roster_id: int) -> dict[str, Any]:
        return self._trades

    def context(self, roster_id: int | None = ROSTER_ID) -> LeagueContext:
        return LeagueContext(self.league_id, roster_id, self)


@dataclass
class Case:
    """One question and what a good answer looks like.

    - tools_required: every one must be called. tools_any: at least one must be.
    - tools_forbidden: none may be called.
    - tool_args: per tool, argument values at least one of its calls must have (strings match
      case-insensitively as substrings).
    - answer_any: the answer mentions at least one of these. answer_none: it mentions none.
    - max_tool_calls: an upper bound on calls, to catch wasteful loops.
    """

    id: str
    question: str
    roster_id: int | None = FixtureLeague.ROSTER_ID
    tools_required: list[str] = field(default_factory=list)
    tools_any: list[str] = field(default_factory=list)
    tools_forbidden: list[str] = field(default_factory=list)
    tool_args: dict[str, dict[str, Any]] = field(default_factory=dict)
    answer_any: list[str] = field(default_factory=list)
    answer_none: list[str] = field(default_factory=list)
    max_tool_calls: int = 6


def load_cases(path: Path = CASES) -> list[Case]:
    return [Case(**c) for c in json.loads(path.read_text())]


@dataclass
class Trace:
    answer: str
    tool_calls: list[dict[str, Any]]
    error: str | None = None
    cost_usd: float | None = None


def trace_from_events(events: list[dict[str, Any]]) -> Trace:
    answer = "".join(e["text"] for e in events if e["type"] == "text")
    calls = [{"name": e["name"], "input": e["input"]} for e in events if e["type"] == "tool_call"]
    end = events[-1] if events else {}
    return Trace(
        answer=answer,
        tool_calls=calls,
        error=end.get("message") if end.get("type") == "error" else None,
        cost_usd=end.get("costUsd"),
    )


def grade(case: Case, trace: Trace) -> list[str]:
    """Every check the trace fails, as readable strings. Empty means the case passed."""
    failures: list[str] = []
    if trace.error:
        failures.append(f"ended with an error: {trace.error}")
    called = [c["name"] for c in trace.tool_calls]
    for name in case.tools_required:
        if name not in called:
            failures.append(f"didn't call {name} (called {called or 'nothing'})")
    if case.tools_any and not any(name in called for name in case.tools_any):
        failures.append(f"called none of {case.tools_any} (called {called or 'nothing'})")
    for name in case.tools_forbidden:
        if name in called:
            failures.append(f"called {name}, which this question shouldn't need")
    for name, expected in case.tool_args.items():
        inputs = [c["input"] or {} for c in trace.tool_calls if c["name"] == name]
        if inputs and not any(_args_match(i, expected) for i in inputs):
            failures.append(f"no {name} call had {expected} (got {inputs})")
    if len(trace.tool_calls) > case.max_tool_calls:
        failures.append(f"made {len(trace.tool_calls)} tool calls, more than {case.max_tool_calls}")
    answer = trace.answer.lower()
    if case.answer_any and not any(s.lower() in answer for s in case.answer_any):
        failures.append(f"answer mentions none of {case.answer_any}")
    for s in case.answer_none:
        if s.lower() in answer:
            failures.append(f"answer mentions '{s}'")
    return failures


def _args_match(actual: dict[str, Any], expected: dict[str, Any]) -> bool:
    for key, want in expected.items():
        got = actual.get(key)
        if isinstance(want, str):
            if not isinstance(got, str) or want.lower() not in got.lower():
                return False
        elif got != want:
            return False
    return True
