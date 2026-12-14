#!/usr/bin/env python3
"""Record real Sleeper and FantasyCalc responses as test fixtures.

The API tests replay these files through WireMock, so the providers are tested against
the real response shapes without calling the live services on every build.

Usage:
    python3 scripts/record_fixtures.py [--league-id ID] [--season YEAR]

With no league ID, the script starts from the example league in Sleeper's docs and walks
its members' leagues until it finds an in-season dynasty league. Personal details
(usernames, display names, team names, avatars, user IDs, league names) are replaced with
stable fake values before anything is written, because the fixtures are committed.
Re-run it from the "Record fixtures" GitHub Actions workflow when a shape changes.
"""

from __future__ import annotations

import argparse
import json
import pathlib
import sys
import time
import urllib.error
import urllib.request

SLEEPER = "https://api.sleeper.app/v1"
FANTASYCALC = "https://api.fantasycalc.com"
SEED_LEAGUE = "289646328504385536"  # example league ID from docs.sleeper.com
OUT = pathlib.Path(__file__).resolve().parent.parent / "api/src/test/resources/fixtures"


def get(url: str):
    req = urllib.request.Request(url, headers={"User-Agent": "dynasty-window-fixture-recorder"})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(req, timeout=60) as resp:
                body = resp.read()
                return json.loads(body) if body else None
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None
            if attempt == 2:
                raise
        except urllib.error.URLError:
            if attempt == 2:
                raise
        time.sleep(2**attempt)
    return None


def find_dynasty_league(season: str) -> str:
    seen: set[str] = set()
    league_queue = [SEED_LEAGUE]
    checked = 0
    while league_queue and checked < 40:
        league_id = league_queue.pop(0)
        users = get(f"{SLEEPER}/league/{league_id}/users") or []
        for u in users:
            uid = u.get("user_id")
            if not uid or uid in seen:
                continue
            seen.add(uid)
            checked += 1
            for lg in get(f"{SLEEPER}/user/{uid}/leagues/nfl/{season}") or []:
                settings = lg.get("settings") or {}
                if settings.get("type") == 2 and lg.get("status") == "in_season" and lg.get("total_rosters") == 12:
                    print(f"found dynasty league {lg['league_id']} via user {uid}", file=sys.stderr)
                    return lg["league_id"]
                league_queue.append(lg["league_id"])
    raise SystemExit("no in-season 12-team dynasty league found; pass --league-id")


class Anonymizer:
    """Replaces personal values with stable fakes, consistently across every file."""

    def __init__(self) -> None:
        self.ids: dict[str, str] = {}
        self.names: dict[str, str] = {}

    def user(self, user_id: str, *names: str | None) -> None:
        n = len(self.ids) + 1
        self.ids.setdefault(user_id, f"9000000000000000{n:02d}")
        for name in names:
            if name and name not in self.names:
                self.names[name] = f"manager{n}"

    def apply(self, text: str) -> str:
        for real, fake in self.ids.items():
            text = text.replace(f'"{real}"', f'"{fake}"')
        for real, fake in sorted(self.names.items(), key=lambda kv: -len(kv[0])):
            text = text.replace(json.dumps(real)[1:-1], fake)
        return text


def scrub_users(users: list[dict]) -> list[dict]:
    for i, u in enumerate(users, start=1):
        u["avatar"] = None
        md = u.get("metadata") or {}
        u["metadata"] = {k: v for k, v in md.items() if k in ("allow_pn",)}
        u["metadata"]["team_name"] = f"Team {i}"
    return users


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--league-id")
    parser.add_argument("--season")
    args = parser.parse_args()

    state = get(f"{SLEEPER}/state/nfl")
    season = args.season or state["league_season"]
    league_id = args.league_id or find_dynasty_league(season)

    league = get(f"{SLEEPER}/league/{league_id}")
    users = get(f"{SLEEPER}/league/{league_id}/users")
    rosters = get(f"{SLEEPER}/league/{league_id}/rosters")
    traded_picks = get(f"{SLEEPER}/league/{league_id}/traded_picks")

    owner = next(u for u in users if u.get("user_id") == rosters[0].get("owner_id"))
    user = get(f"{SLEEPER}/user/{owner['user_id']}")
    user_leagues = [lg for lg in (get(f"{SLEEPER}/user/{owner['user_id']}/leagues/nfl/{season}") or [])
                    if lg["league_id"] == league_id]

    trade_week, transactions = 1, []
    for week in range(1, 19):
        txs = get(f"{SLEEPER}/league/{league_id}/transactions/{week}") or []
        if any(t.get("type") == "trade" for t in txs):
            trade_week, transactions = week, txs
            break

    anon = Anonymizer()
    for u in users:
        anon.user(u["user_id"], u.get("username"), u.get("display_name"))
    league["name"] = "Fixture Dynasty League"
    league["avatar"] = None
    league["metadata"] = None
    for lg in user_leagues:
        lg["name"] = "Fixture Dynasty League"
        lg["avatar"] = None
    user["avatar"] = None
    user["username"] = anon.names.get(user.get("display_name"), "manager1")
    for r in rosters:  # per-player nicknames are free text written by managers
        r["metadata"] = {k: v for k, v in (r.get("metadata") or {}).items() if not k.startswith("p_nick_")}
    scrub_users(users)

    # The full player map is ~5 MB; keep only rostered players plus a few unrostered ones.
    players = get(f"{SLEEPER}/players/nfl")
    rostered = {p for r in rosters for p in (r.get("players") or []) + (r.get("taxi") or []) + (r.get("reserve") or [])}
    extras = [pid for pid, p in players.items() if pid not in rostered and p.get("position") in ("QB", "RB", "WR", "TE")][:20]
    players = {pid: players[pid] for pid in sorted(rostered | set(extras)) if pid in players}

    num_qbs = 2 if "SUPER_FLEX" in league.get("roster_positions", []) or league["roster_positions"].count("QB") > 1 else 1
    ppr = league.get("scoring_settings", {}).get("rec", 0)
    fc_url = f"{FANTASYCALC}/values/current?isDynasty=true&numQbs={num_qbs}&numTeams=12&ppr={ppr:g}"
    values = get(fc_url)

    files = {
        "sleeper/state_nfl.json": state,
        "sleeper/user.json": user,
        "sleeper/user_leagues.json": user_leagues,
        "sleeper/league.json": league,
        "sleeper/league_users.json": users,
        "sleeper/league_rosters.json": rosters,
        "sleeper/league_traded_picks.json": traded_picks,
        f"sleeper/league_transactions_week{trade_week}.json": transactions,
        "sleeper/players_nfl_subset.json": players,
        "fantasycalc/values_current.json": values,
    }
    meta = {
        "recorded_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "season": season,
        "trade_week": trade_week,
        "fantasycalc_url": fc_url,
        "note": "Real responses with personal details replaced. Regenerate with scripts/record_fixtures.py.",
    }
    for rel, data in {**files, "README.json": meta}.items():
        path = OUT / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(anon.apply(json.dumps(data, indent=1, sort_keys=False)) + "\n")
        print(f"wrote {path.relative_to(OUT)}", file=sys.stderr)


if __name__ == "__main__":
    main()
