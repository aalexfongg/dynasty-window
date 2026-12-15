import asyncio
import json

from app.assistant.evals import FixtureLeague
from app.assistant.league_api import LeagueApiError
from app.assistant.tools import TOOLS, TradeIdeasInput, run_tool, trade_ideas

league = FixtureLeague()
# Expectations come from the recorded responses, so re-recording fixtures doesn't break them.
PROJECTION = asyncio.run(league.projection(league.league_id))
TRADES = asyncio.run(league.trades(league.league_id, 1))
SUGGESTIONS = TRADES["suggestions"]


def suggestions_with(name):
    return [s for s in SUGGESTIONS if name in [a["name"] for a in s["give"] + s["get"]]]


def call(name, you=1, **args):
    outcome = asyncio.run(run_tool(name, args, league.context(you)))
    return outcome, (json.loads(outcome.content) if outcome.ok else None)


def test_every_tool_has_a_schema_and_streams_input_eagerly():
    names = {t["name"] for t in TOOLS}
    assert names == {"league_overview", "team_details", "find_players", "trade_ideas"}
    for t in TOOLS:
        assert t["input_schema"]["additionalProperties"] is False
        assert t["eager_input_streaming"] is True
        assert len(t["description"]) > 80, "descriptions say when to call the tool"


def test_league_overview_lists_every_team_and_marks_yours():
    outcome, result = call("league_overview")
    assert outcome.ok
    assert len(result["teams"]) == 12
    mine = [t for t in result["teams"] if t.get("you")]
    assert [t["team"] for t in mine] == ["Team 1"]
    team1 = next(t for t in PROJECTION["teams"] if t["rosterId"] == 1)
    assert mine[0]["window"] == team1["window"]["label"]
    assert mine[0]["rank"] == [s["rank"] for s in team1["seasons"]]
    assert result["seasons"] == [2026, 2027, 2028]


def test_league_overview_is_small_enough_to_send_every_time():
    outcome, _ = call("league_overview")
    assert len(outcome.content) < 3000


def test_team_details_defaults_to_your_team_with_depth():
    outcome, result = call("team_details")
    assert result["team"] == "Team 1" and result["you"] is True
    assert result["starters"][0] == {
        "slot": "QB",
        "name": "Trevor Lawrence",
        "position": "QB",
        "age": 27.2,
        "marketValue": 2986,
        "projectedValue": result["starters"][0]["projectedValue"],
    }
    assert all(s.get("position") not in ("K", "DEF") for s in result["starters"])
    depth = {d["position"]: d for d in result["depth"]}
    mine = next(t for t in TRADES["teams"] if t["rosterId"] == 1)
    for d in mine["depth"]:
        assert depth[d["position"]]["status"] == d["status"]
        assert depth[d["position"]]["weakestSlot"] == d["weakestSlot"]
    assert len(result["bench"]) <= 10


def test_team_details_for_a_later_season_and_another_team():
    _, result = call("team_details", roster_id=4, season_offset=2)
    assert result["team"] == "Team 14" and result["season"] == 2028
    assert "you" not in result
    assert "fitWithYou" in result


def test_team_details_rejects_unknown_roster():
    outcome, _ = call("team_details", roster_id=99)
    assert not outcome.ok and "No roster 99" in outcome.content


def test_find_players_by_full_name_partial_name_and_typo():
    _, result = call("find_players", query="Garrett Wilson")
    top = result["matches"][0]
    assert top["name"] == "Garrett Wilson" and top["team"] == "Team 14"
    owner = next(t for t in PROJECTION["teams"] if t["teamName"] == "Team 14")
    slot = next(
        (
            sp["slot"]
            for sp in owner["seasons"][0]["starters"]
            if (sp["player"] or {}).get("name") == "Garrett Wilson"
        ),
        None,
    )
    assert top["startsThisSeason"] == slot
    assert len(top["projectedValue"]) == 3

    _, result = call("find_players", query="mcbride")
    assert result["matches"][0]["name"] == "Trey McBride"
    assert result["matches"][0]["yours"] is True
    assert result["matches"][0]["startsThisSeason"] == "TE"

    _, result = call("find_players", query="Garret Wilsen")
    assert result["matches"][0]["name"] == "Garrett Wilson"


def test_find_players_without_a_match_says_so():
    _, result = call("find_players", query="Zyxwv Quentinson")
    assert result["matches"] == [] and "free agent" in result["note"]


def test_trade_ideas_filters_by_player_partner_and_position():
    _, everything = call("trade_ideas", limit=8)
    assert everything["totalSuggestions"] == len(SUGGESTIONS)
    assert len(everything["trades"]) == min(8, len(SUGGESTIONS))
    assert [t["id"] for t in everything["trades"]] == [s["id"] for s in SUGGESTIONS[:8]], (
        "best first"
    )

    _, by_player = call("trade_ideas", player="rhamondre", limit=8)
    assert by_player["matching"] == len(suggestions_with("Rhamondre Stevenson")) > 0
    for t in by_player["trades"]:
        names = [a.get("name") for a in t["youGive"] + t["youGet"]]
        assert "Rhamondre Stevenson" in names

    _, by_partner = call("trade_ideas", partner_roster_id=7)
    assert by_partner["matching"] == sum(s["partnerRosterId"] == 7 for s in SUGGESTIONS) > 0
    assert {t["partner"]["team"] for t in by_partner["trades"]} == {"Team 10"}

    _, by_position = call("trade_ideas", position="WR")
    assert by_position["matching"] == sum("WR" in s["positions"] for s in SUGGESTIONS) > 0


def test_trade_ideas_are_compact_and_keep_the_reasons():
    _, result = call("trade_ideas", limit=1)
    t = result["trades"][0]
    best = SUGGESTIONS[0]
    assert t["reasons"] == best["reasons"] and t["partner"]["team"] == best["partnerTeamName"]
    first = best["get"][0]
    if first["kind"] == "PICK":
        assert t["youGet"][0] == {"pick": first["name"], "value": first["marketValue"]}
    else:
        assert t["youGet"][0]["name"] == first["name"]
    assert set(t) >= {"yourStrengthChangePct", "theirStrengthChangePct", "fairnessRatio"}


def test_trade_ideas_without_a_match_explains_why():
    _, result = call("trade_ideas", player="Josh Allen")
    assert result["matching"] == 0 and "both teams" in result["note"]


def test_trade_ideas_need_your_team():
    outcome, _ = call("trade_ideas", you=None)
    assert not outcome.ok and "Trade ideas page" in outcome.content


def test_invalid_and_unknown_calls_come_back_as_errors():
    outcome, _ = call("trade_ideas", position="K")
    assert not outcome.ok and outcome.content.startswith("Invalid input")
    outcome, _ = call("trade_ideas", league_id="123")
    assert not outcome.ok, "extra keys are rejected"
    outcome, _ = call("find_players")
    assert not outcome.ok
    outcome, _ = call("delete_league")
    assert not outcome.ok and "Unknown tool" in outcome.content


def test_league_api_failures_become_tool_errors():
    class Down:
        async def projection(self, league_id):
            raise LeagueApiError("FantasyCalc is unavailable right now.")

        async def trades(self, league_id, roster_id):
            raise LeagueApiError("FantasyCalc is unavailable right now.")

    from app.assistant.tools import LeagueContext

    outcome = asyncio.run(run_tool("league_overview", {}, LeagueContext("1", 1, Down())))
    assert not outcome.ok and outcome.content == "FantasyCalc is unavailable right now."


def test_trade_ideas_tolerate_missing_fields():
    result, _ = trade_ideas({"suggestions": [{"id": "x"}]}, TradeIdeasInput())
    assert result["trades"][0]["id"] == "x"
