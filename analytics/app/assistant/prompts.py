"""The assistant's system prompt.

It is split in two: a fixed part that never changes between requests (so it and the tool
definitions are served from the prompt cache), and a short per-chat part naming the league and the
user's team.
"""

from __future__ import annotations

from pathlib import Path

SYSTEM_PROMPT = (Path(__file__).parent / "system_prompt.md").read_text(encoding="utf-8")


def chat_context(
    league_name: str | None, league_id: str, team_name: str | None, roster_id: int | None
) -> str:
    league = (
        f'"{league_name}" (Sleeper league {league_id})'
        if league_name
        else f"Sleeper league {league_id}"
    )
    if roster_id is None:
        team = (
            "The user hasn't picked their team in this league, so trade ideas aren't available yet."
        )
    elif team_name:
        team = f'The user manages "{team_name}" (roster {roster_id}).'
    else:
        team = f"The user manages roster {roster_id}."
    return f"This chat is about {league}. {team}"
