import { describe, expect, it } from 'vitest'
import type { ProjectionResponse, TeamProjection } from '../api/types'
import { FIXTURE_USER_ID, fixtureProjection } from '../test/render'
import { chartRows, findUserTeam, rankDelta, sortTeams, staleSources, teamKey } from './projection'

const team = (rosterId: number, name: string, ranks: number[], strengths: number[], tier: TeamProjection['window']['tier'] = 'FRINGE') =>
  ({
    rosterId,
    ownerId: `u${rosterId}`,
    ownerName: null,
    teamName: name,
    window: { tier, trend: 'STEADY', label: tier, reasons: [] },
    seasons: ranks.map((rank, k) => ({ season: 2026 + k, yearOffset: k, rank, strength: strengths[k] })),
  }) as unknown as TeamProjection

describe('chartRows', () => {
  it('makes one row per season with a column per team', () => {
    const rows = chartRows(fixtureProjection, 'strength')
    expect(rows.map((r) => r.season)).toEqual([2026, 2027, 2028])
    const first = fixtureProjection.teams[0]
    expect(rows[2][teamKey(first)]).toBe(first.seasons[2].strength)
    expect(Object.keys(rows[0])).toHaveLength(fixtureProjection.teams.length + 1)
  })

  it('plots ranks for the rank metric', () => {
    const rows = chartRows(fixtureProjection, 'rank')
    const ranks2027 = fixtureProjection.teams.map((t) => rows[1][teamKey(t)]).sort((a, b) => a - b)
    expect(ranks2027).toEqual([1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12])
  })
})

describe('rankDelta', () => {
  it('is positive when a team moves up', () => {
    const t = team(1, 'A', [12, 9, 10], [1, 2, 3])
    expect(rankDelta(t, 0)).toBeNull()
    expect(rankDelta(t, 1)).toBe(3)
    expect(rankDelta(t, 2)).toBe(-1)
  })
})

describe('sortTeams', () => {
  const teams = [
    team(1, 'Team 10', [2, 1, 1], [900, 950, 990], 'CONTENDER'),
    team(2, 'Team 2', [3, 3, 2], [800, 820, 900], 'REBUILD'),
    team(3, 'Team 1', [1, 2, 3], [1000, 900, 800], 'CONTENDER'),
  ]

  it('sorts a season column by strength', () => {
    expect(sortTeams(teams, { column: 'season', seasonIndex: 2 }, 'desc').map((t) => t.rosterId)).toEqual([1, 2, 3])
    expect(sortTeams(teams, { column: 'season', seasonIndex: 0 }, 'desc').map((t) => t.rosterId)).toEqual([3, 1, 2])
  })

  it('sorts names naturally, so Team 2 comes before Team 10', () => {
    expect(sortTeams(teams, { column: 'team' }, 'asc').map((t) => t.teamName)).toEqual(['Team 1', 'Team 2', 'Team 10'])
  })

  it('sorts by window tier, then by current rank', () => {
    expect(sortTeams(teams, { column: 'tier' }, 'asc').map((t) => t.rosterId)).toEqual([3, 1, 2])
  })

  it('does not mutate its input', () => {
    const before = teams.map((t) => t.rosterId)
    sortTeams(teams, { column: 'team' }, 'desc')
    expect(teams.map((t) => t.rosterId)).toEqual(before)
  })
})

describe('findUserTeam', () => {
  it("finds the user's roster by owner ID", () => {
    expect(findUserTeam(fixtureProjection, FIXTURE_USER_ID)?.teamName).toBe('Team 1')
    expect(findUserTeam(fixtureProjection, 'someone-else')).toBeUndefined()
    expect(findUserTeam(fixtureProjection, undefined)).toBeUndefined()
  })
})

describe('staleSources', () => {
  const withSources = (league: boolean, players: boolean, values: boolean): ProjectionResponse => {
    const f = (stale: boolean) => ({ asOf: '2026-12-14T12:00:00Z', ageSeconds: 0, stale })
    return { ...fixtureProjection, sources: { league: f(league), players: f(players), values: f(values) } }
  }

  it('names each unavailable upstream once', () => {
    expect(staleSources(withSources(false, false, false))).toEqual([])
    expect(staleSources(withSources(false, false, true))).toEqual(['FantasyCalc'])
    expect(staleSources(withSources(true, true, false))).toEqual(['Sleeper'])
    expect(staleSources(withSources(false, true, true))).toEqual(['Sleeper', 'FantasyCalc'])
  })
})
