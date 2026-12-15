"""Runs the eval cases on the real model and prints a pass/fail table with each case's cost.

    cd analytics
    ANTHROPIC_API_KEY=... uv run python evals/run_evals.py
    ANTHROPIC_API_KEY=... uv run python evals/run_evals.py --case off-topic --model claude-haiku-5-5

This calls the Claude API and costs money: a few cents per case on the default model, so a full run
costs well under a dollar. League data comes from the recorded fixtures, not the Java API.
"""

from __future__ import annotations

import argparse
import asyncio
import os
import sys
from dataclasses import replace
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from app.assistant.agent import Agent  # noqa: E402
from app.assistant.config import Settings  # noqa: E402
from app.assistant.evals import FixtureLeague, grade, load_cases, trace_from_events  # noqa: E402
from app.assistant.model import ClaudeModel  # noqa: E402


async def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--case", action="append", help="Run only this case ID (repeatable)")
    parser.add_argument("--model", help="Override ASSISTANT_MODEL")
    args = parser.parse_args()
    if not os.environ.get("ANTHROPIC_API_KEY"):
        print("Set ANTHROPIC_API_KEY to run the evals (they call the Claude API).")
        return 2

    settings = Settings.from_env()
    if args.model:
        settings = replace(settings, model=args.model)
    agent = Agent(ClaudeModel(settings), settings)
    league = FixtureLeague()
    cases = [c for c in load_cases() if not args.case or c.id in args.case]

    passed, total_cost = 0, 0.0
    for case in cases:
        history = [{"role": "user", "content": case.question}]
        events = [
            e async for e in agent.run(history, league.context(case.roster_id), "Fixture League")
        ]
        trace = trace_from_events(events)
        failures = grade(case, trace)
        total_cost += trace.cost_usd or 0.0
        passed += not failures
        tools = ", ".join(c["name"] for c in trace.tool_calls) or "no tools"
        status = "PASS" if not failures else "FAIL"
        print(f"{status}  {case.id:<26} ${trace.cost_usd or 0:.4f}  {tools}")
        for f in failures:
            print(f"      - {f}")
    print(f"\n{passed}/{len(cases)} passed on {settings.model}, total ${total_cost:.4f}")
    return 0 if passed == len(cases) else 1


if __name__ == "__main__":
    raise SystemExit(asyncio.run(main()))
