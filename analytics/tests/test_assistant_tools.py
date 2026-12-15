import asyncio
import json

from app.assistant.evals import FixtureLeague
from app.assistant.league_api import LeagueApiError
from app.assistant.tools import TOOLS, TradeIdeasInput, run_tool, trade_ideas

league = FixtureLeague()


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
    assert mine[0]["window"] == "Retool"
    assert mine[0]["rank"] == [9, 10, 9]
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
    assert depth["RB"]["status"] == "THIN" and depth["RB"]["weakestSlot"] == "RB2"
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
    assert top["startsThisSeason"] is None, "he's on Team 14's bench"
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
    assert everything["totalSuggestions"] == 32 and len(everything["trades"]) == 8

    _, by_player = call("trade_ideas", player="rhamondre", limit=8)
    assert by_player["matching"] == 13
    for t in by_player["trades"]:
        names = [a.get("name") for a in t["youGive"] + t["youGet"]]
        assert "Rhamondre Stevenson" in names

    _, by_partner = call("trade_ideas", partner_roster_id=7)
    assert by_partner["matching"] == 5
    assert {t["partner"]["team"] for t in by_partner["trades"]} == {"Team 10"}

    _, by_position = call("trade_ideas", position="WR")
    assert by_position["matching"] > 0


def test_trade_ideas_are_compact_and_keep_the_reasons():
    _, result = call("trade_ideas", limit=1)
    t = result["trades"][0]
    assert t["reasons"] and t["partner"]["team"]
    assert t["youGet"][0] == {"pick": "2028 1st", "value": 2290}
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
