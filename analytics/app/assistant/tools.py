"""The assistant's tools: read-only views over the Java API, trimmed to what the model needs.

The projection response is about 200 KB of JSON, far too much to hand the model on every call
(cost, and attention). Each tool returns a compact summary instead: a few hundred to a few thousand
tokens.

Tools are bound to the league (and your roster) the chat was opened from. The model never passes a
league ID, so it can't wander into another league.
"""

from __future__ import annotations

import difflib
import json
import re
import unicodedata
from dataclasses import dataclass
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field, ValidationError

from .league_api import LeagueApiError, LeagueData

POSITIONS = ["QB", "RB", "WR", "TE"]
MAX_BENCH = 10
MAX_PLAYER_MATCHES = 5
MAX_TRADES = 8


@dataclass(frozen=True)
class LeagueContext:
    league_id: str
    roster_id: int | None
    api: LeagueData


@dataclass(frozen=True)
class ToolOutcome:
    ok: bool
    content: str
    summary: str


# Inputs. Extra keys are rejected so a malformed call comes back as an error the model can fix.


class _Input(BaseModel):
    model_config = ConfigDict(extra="forbid")


class LeagueOverviewInput(_Input):
    pass


class TeamDetailsInput(_Input):
    roster_id: int | None = None
    season_offset: int = Field(default=0, ge=0, le=2)


class FindPlayersInput(_Input):
    query: str = Field(min_length=2, max_length=60)


class TradeIdeasInput(_Input):
    partner_roster_id: int | None = None
    position: Literal["QB", "RB", "WR", "TE"] | None = None
    player: str | None = Field(default=None, min_length=2, max_length=60)
    limit: int = Field(default=5, ge=1, le=MAX_TRADES)


TOOLS: list[dict[str, Any]] = [
    {
        "name": "league_overview",
        "description": (
            "Every team in the league with its window label (Contender, Fringe, Retool, Rebuild, "
            "plus a trend such as 'closing window') and its projected strength and rank for this "
            "season and the next two. Also says which team is the user's. Call this first for any "
            "question about where teams stand, who is contending or rebuilding, or when you need "
            "roster IDs for the other tools."
        ),
        "input_schema": {"type": "object", "properties": {}, "additionalProperties": False},
    },
    {
        "name": "team_details",
        "description": (
            "One team's optimal starting lineup, top bench players, draft picks, the reasons "
            "behind its window label, its depth by position compared with the league median (THIN "
            "means a need, DEEP means surplus), and its manager's trade history. Call this when "
            "the user asks about a specific team's roster, needs or surplus, including their own "
            "(omit roster_id for the user's team)."
        ),
        "input_schema": {
            "type": "object",
            "properties": {
                "roster_id": {
                    "type": "integer",
                    "description": "Roster ID from league_overview. Omit for the user's own team.",
                },
                "season_offset": {
                    "type": "integer",
                    "enum": [0, 1, 2],
                    "description": "0 for this season's lineup (default), 1 or 2 for later.",
                },
            },
            "additionalProperties": False,
        },
    },
    {
        "name": "find_players",
        "description": (
            "Look up players by name across every roster in the league: who owns them, position, "
            "age, today's market value and their age-adjusted projected value for each of the "
            "three seasons, and whether they start. Call this whenever the user names a player, "
            "before saying anything about that player."
        ),
        "input_schema": {
            "type": "object",
            "properties": {
                "query": {
                    "type": "string",
                    "description": "Full or partial name, e.g. 'Garrett Wilson' or 'McBride'.",
                },
            },
            "required": ["query"],
            "additionalProperties": False,
        },
    },
    {
        "name": "trade_ideas",
        "description": (
            "Win-win trade suggestions for the user's team from the trade engine, best first. "
            "Each one lists what the user gives and gets, how much each side's window-weighted "
            "strength changes, fairness at market value with a consolidation premium, an "
            "acceptance score, and plain-English reasons. Filter by partner, position, or a "
            "player in the deal. Call this for any question about trades, buying, selling, or who "
            "to trade a player to. Only suggest trades this tool returns."
        ),
        "input_schema": {
            "type": "object",
            "properties": {
                "partner_roster_id": {
                    "type": "integer",
                    "description": "Only trades with this roster (ID from league_overview).",
                },
                "position": {
                    "type": "string",
                    "enum": POSITIONS,
                    "description": "Only trades that move a player at this position.",
                },
                "player": {
                    "type": "string",
                    "description": "Only trades including this player, either side (partial ok).",
                },
                "limit": {
                    "type": "integer",
                    "description": f"How many to return, 1 to {MAX_TRADES} (default 5).",
                },
            },
            "additionalProperties": False,
        },
    },
]

# Inputs are a few short fields, so streaming them eagerly costs nothing; the inputs are validated
# below.
for _tool in TOOLS:
    _tool["eager_input_streaming"] = True

_INPUTS: dict[str, type[_Input]] = {
    "league_overview": LeagueOverviewInput,
    "team_details": TeamDetailsInput,
    "find_players": FindPlayersInput,
    "trade_ideas": TradeIdeasInput,
}


async def run_tool(name: str, raw_input: Any, ctx: LeagueContext) -> ToolOutcome:
    """Runs one tool call. Every failure becomes an error result the model can read and explain."""
    model = _INPUTS.get(name)
    if model is None:
        return _error(f"Unknown tool '{name}'.")
    try:
        args = model.model_validate(raw_input if isinstance(raw_input, dict) else {})
    except ValidationError as e:
        return _error(
            "Invalid input: "
            + "; ".join(f"{'.'.join(map(str, x['loc']))}: {x['msg']}" for x in e.errors())
        )
    try:
        if isinstance(args, LeagueOverviewInput):
            result, summary = league_overview(
                await ctx.api.projection(ctx.league_id), ctx.roster_id
            )
        elif isinstance(args, TeamDetailsInput):
            result, summary = await _team_details(args, ctx)
        elif isinstance(args, FindPlayersInput):
            result, summary = find_players(
                await ctx.api.projection(ctx.league_id), args.query, ctx.roster_id
            )
        else:
            assert isinstance(args, TradeIdeasInput)
            if ctx.roster_id is None:
                return _error(
                    "The user hasn't picked their team in this league yet, so there are no trade "
                    "ideas. Ask them to choose their team on the Trade ideas page."
                )
            result, summary = trade_ideas(await ctx.api.trades(ctx.league_id, ctx.roster_id), args)
    except LeagueApiError as e:
        return _error(str(e))
    return ToolOutcome(True, json.dumps(result, separators=(",", ":")), summary)


def _error(message: str) -> ToolOutcome:
    return ToolOutcome(False, message, message)


# Views. Pure functions over the API's JSON, so they're tested against recorded responses.


def league_overview(projection: dict[str, Any], you: int | None) -> tuple[dict[str, Any], str]:
    teams = [
        {
            "rosterId": t["rosterId"],
            "team": t.get("teamName"),
            "owner": t.get("ownerName"),
            **({"you": True} if t["rosterId"] == you else {}),
            "window": t.get("window", {}).get("label"),
            "strength": [s.get("strength") for s in t.get("seasons", [])],
            "rank": [s.get("rank") for s in t.get("seasons", [])],
        }
        for t in projection.get("teams", [])
    ]
    result = {
        "league": projection.get("leagueName"),
        "seasons": projection.get("seasons"),
        "teams": teams,
        "yourRosterId": you,
        **_format_notes(projection),
    }
    return result, f"{len(teams)} teams"


async def _team_details(args: TeamDetailsInput, ctx: LeagueContext) -> tuple[dict[str, Any], str]:
    roster_id = args.roster_id if args.roster_id is not None else ctx.roster_id
    if roster_id is None:
        raise LeagueApiError(
            "No roster_id given and the user hasn't picked their team. Pass a roster_id from "
            "league_overview."
        )
    projection = await ctx.api.projection(ctx.league_id)
    outlook = None
    if ctx.roster_id is not None:
        trades = await ctx.api.trades(ctx.league_id, ctx.roster_id)
        outlook = next((t for t in trades.get("teams", []) if t.get("rosterId") == roster_id), None)
    return team_details(projection, roster_id, args.season_offset, outlook, ctx.roster_id)


def team_details(
    projection: dict[str, Any],
    roster_id: int,
    season_offset: int,
    outlook: dict[str, Any] | None,
    you: int | None,
) -> tuple[dict[str, Any], str]:
    team = next((t for t in projection.get("teams", []) if t.get("rosterId") == roster_id), None)
    if team is None:
        raise LeagueApiError(
            f"No roster {roster_id} in this league. Use league_overview for roster IDs."
        )
    seasons = team.get("seasons", [])
    season = seasons[min(season_offset, len(seasons) - 1)] if seasons else {}
    bench = sorted(season.get("bench", []), key=lambda p: -(p.get("projectedValue") or 0))
    result: dict[str, Any] = {
        "rosterId": roster_id,
        "team": team.get("teamName"),
        "owner": team.get("ownerName"),
        **({"you": True} if roster_id == you else {}),
        "window": team.get("window", {}).get("label"),
        "windowReasons": team.get("window", {}).get("reasons", []),
        "season": season.get("season"),
        "strength": season.get("strength"),
        "rank": season.get("rank"),
        "averageStarterAge": season.get("averageStarterAge"),
        "starters": [
            {"slot": spot.get("slot"), **_player(spot.get("player"))}
            if spot.get("player")
            else {"slot": spot.get("slot"), "empty": True}
            for spot in season.get("starters", [])
            if (spot.get("player") or {}).get("position") not in ("K", "DEF")
        ],
        "bench": [_player(p) for p in bench[:MAX_BENCH]],
        "benchNotShown": max(0, len(bench) - MAX_BENCH),
        "picks": [
            {"pick": p.get("label"), "value": p.get("value")} for p in season.get("picks", [])
        ],
    }
    if outlook:
        result["depth"] = [
            {
                "position": d.get("position"),
                "status": d.get("status"),
                "weakestSlot": d.get("weakestSlot"),
                "starterValue": d.get("starterValue"),
                "leagueMedian": d.get("medianStarterValue"),
                "leagueRank": d.get("leagueRank"),
                "startableBackups": d.get("startableBackups"),
            }
            for d in outlook.get("depth", [])
        ]
        if roster_id != you and outlook.get("fitWithYou") is not None:
            result["fitWithYou"] = outlook.get("fitWithYou")
        profile = outlook.get("profile") or {}
        if profile.get("highlights"):
            result["managerTradeHistory"] = profile["highlights"]
    return result, f"{team.get('teamName')}, {season.get('season')}"


def find_players(
    projection: dict[str, Any], query: str, you: int | None
) -> tuple[dict[str, Any], str]:
    seasons = projection.get("seasons", [])
    # playerId -> what we know, built from every season so projected values line up.
    players: dict[str, dict[str, Any]] = {}
    for team in projection.get("teams", []):
        for k, season in enumerate(team.get("seasons", [])):
            spots = [(s.get("slot"), s.get("player")) for s in season.get("starters", [])]
            spots += [(None, p) for p in season.get("bench", [])]
            for slot, p in spots:
                if not p or p.get("position") in ("K", "DEF"):
                    continue
                entry = players.setdefault(
                    p["playerId"],
                    {
                        "name": p.get("name"),
                        "position": p.get("position"),
                        "nflTeam": p.get("nflTeam"),
                        "age": p.get("age"),
                        "marketValue": p.get("marketValue"),
                        "projectedValue": [None] * len(seasons),
                        "rosterId": team["rosterId"],
                        "team": team.get("teamName"),
                        **({"yours": True} if team["rosterId"] == you else {}),
                        "startsThisSeason": None,
                    },
                )
                if k < len(entry["projectedValue"]):
                    entry["projectedValue"][k] = p.get("projectedValue")
                if k == 0:
                    entry["startsThisSeason"] = slot
    matches = _match(query, players)
    result = {
        "query": query,
        "seasons": seasons,
        "matches": matches[:MAX_PLAYER_MATCHES],
        **(
            {}
            if matches
            else {
                "note": "No rostered player matches. They may be a free agent, or the name "
                "is misspelled."
            }
        ),
    }
    return result, f"{len(matches)} match{'es' if len(matches) != 1 else ''} for '{query}'"


def _match(query: str, players: dict[str, dict[str, Any]]) -> list[dict[str, Any]]:
    q = _norm(query)
    exact, partial = [], []
    for p in players.values():
        name = _norm(p["name"] or "")
        if name == q:
            exact.append(p)
        elif q in name or all(word in name.split() for word in q.split()):
            partial.append(p)
    if exact or partial:
        return exact + sorted(partial, key=lambda p: -(p["marketValue"] or 0))
    names = {_norm(p["name"] or ""): p for p in players.values()}
    close = difflib.get_close_matches(q, list(names), n=MAX_PLAYER_MATCHES, cutoff=0.75)
    return [names[n] for n in close]


def _norm(s: str) -> str:
    s = unicodedata.normalize("NFKD", s).encode("ascii", "ignore").decode().lower()
    return " ".join(re.sub(r"[^a-z0-9 ]", "", s).split())


def trade_ideas(trades: dict[str, Any], args: TradeIdeasInput) -> tuple[dict[str, Any], str]:
    suggestions = trades.get("suggestions", [])
    matching = []
    for s in suggestions:
        if (
            args.partner_roster_id is not None
            and s.get("partnerRosterId") != args.partner_roster_id
        ):
            continue
        if args.position and args.position not in (s.get("positions") or []):
            continue
        if args.player:
            q = _norm(args.player)
            names = [_norm(a.get("name") or "") for a in s.get("give", []) + s.get("get", [])]
            if not any(q in n for n in names):
                continue
        matching.append(s)
    result: dict[str, Any] = {
        "totalSuggestions": len(suggestions),
        "matching": len(matching),
        "trades": [_trade(s) for s in matching[: args.limit]],
    }
    if not matching:
        result["note"] = (
            "No suggestion matches these filters. The engine only suggests trades that raise both "
            "teams' window-weighted strength and are fair at market value, so none exists for "
            "this combination."
        )
    return result, f"{len(matching)} of {len(suggestions)} trades"


def _trade(s: dict[str, Any]) -> dict[str, Any]:
    fairness = s.get("fairness") or {}
    return {
        "id": s.get("id"),
        "partner": {
            "rosterId": s.get("partnerRosterId"),
            "team": s.get("partnerTeamName"),
            "owner": s.get("partnerOwnerName"),
            "window": s.get("partnerTier"),
        },
        "shape": s.get("shape"),
        "youGive": [_asset(a) for a in s.get("give", [])],
        "youGet": [_asset(a) for a in s.get("get", [])],
        "yourStrengthChangePct": (s.get("mine") or {}).get("changePct"),
        "yourChangeBySeason": (s.get("mine") or {}).get("perSeasonChange"),
        "theirStrengthChangePct": (s.get("partner") or {}).get("changePct"),
        "fairnessRatio": fairness.get("ratio"),
        "consolidationPremium": fairness.get("premium"),
        "bestAssetTo": fairness.get("bestAssetTo"),
        "acceptance": s.get("acceptance"),
        "reasons": s.get("reasons", []),
    }


def _asset(a: dict[str, Any]) -> dict[str, Any]:
    if a.get("kind") == "PICK":
        return {"pick": a.get("name"), "value": a.get("marketValue")}
    return {
        "name": a.get("name"),
        "position": a.get("position"),
        "age": a.get("age"),
        "value": a.get("marketValue"),
    }


def _player(p: dict[str, Any] | None) -> dict[str, Any]:
    p = p or {}
    return {
        "name": p.get("name"),
        "position": p.get("position"),
        "age": p.get("age"),
        "marketValue": p.get("marketValue"),
        "projectedValue": p.get("projectedValue"),
    }


def _format_notes(projection: dict[str, Any]) -> dict[str, Any]:
    notes: dict[str, Any] = {"valueSource": projection.get("valueSource")}
    fmt = projection.get("valueFormat") or {}
    if fmt.get("approximations"):
        notes["approximations"] = fmt["approximations"]
    fresh = projection.get("freshness") or {}
    if fresh.get("asOf"):
        notes["valuesAsOf"] = fresh["asOf"]
    if fresh.get("stale"):
        notes["stale"] = True
    return notes
