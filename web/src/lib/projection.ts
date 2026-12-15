import type { ProjectionResponse, TeamProjection } from '../api/types'

export type ChartMetric = 'strength' | 'rank'

/** One row per season with a column per team, keyed by roster ID: the shape Recharts plots as one line per team. */
export type ChartRow = { season: number } & Record<string, number>

export function chartRows(projection: ProjectionResponse, metric: ChartMetric): ChartRow[] {
  return projection.seasons.map((season, k) => {
    const row: ChartRow = { season } as ChartRow
    for (const team of projection.teams) {
      const s = team.seasons[k]
      if (s) row[teamKey(team)] = metric === 'strength' ? s.strength : s.rank
    }
    return row
  })
}

export function teamKey(team: TeamProjection): string {
  return `r${team.rosterId}`
}

/** The signed-in manager's team, if they own one in this league. */
export function findUserTeam(projection: ProjectionResponse, userId: string | null | undefined) {
  if (!userId) return undefined
  return projection.teams.find((t) => t.ownerId === userId)
}

/**
 * Rank change into season `k` from the season before, positive when the team moves up (12th -> 9th is +3).
 * Null for the first season.
 */
export function rankDelta(team: TeamProjection, k: number): number | null {
  if (k === 0) return null
  const prev = team.seasons[k - 1]
  const cur = team.seasons[k]
  if (!prev || !cur) return null
  return prev.rank - cur.rank
}

export type SortKey = { column: 'team' | 'tier' | 'season'; seasonIndex?: number }
export type SortDir = 'asc' | 'desc'

const TIER_ORDER = { CONTENDER: 0, FRINGE: 1, RETOOL: 2, REBUILD: 3 } as const

/** Sorts teams for the table. Season columns sort by strength (desc = strongest first). */
export function sortTeams(teams: TeamProjection[], key: SortKey, dir: SortDir): TeamProjection[] {
  const sign = dir === 'asc' ? 1 : -1
  const cmp = (a: TeamProjection, b: TeamProjection): number => {
    switch (key.column) {
      case 'team':
        return a.teamName.localeCompare(b.teamName, undefined, { numeric: true })
      case 'tier':
        return TIER_ORDER[a.window.tier] - TIER_ORDER[b.window.tier] || a.seasons[0].rank - b.seasons[0].rank
      case 'season': {
        const k = key.seasonIndex ?? 0
        return (a.seasons[k]?.strength ?? 0) - (b.seasons[k]?.strength ?? 0)
      }
    }
  }
  return [...teams].sort((a, b) => sign * cmp(a, b))
}

export type StaleSource = 'Sleeper' | 'FantasyCalc'

/** The parts of a projection or trades response that say where its data came from and how old it is. */
export type SourcedResponse = Pick<ProjectionResponse, 'sources' | 'valueFormat' | 'valueSource'>

/** Which upstream sources were unavailable, so the banner can name them. Players and leagues both come from Sleeper. */
export function staleSources(projection: SourcedResponse): StaleSource[] {
  const out: StaleSource[] = []
  if (projection.sources.league.stale || projection.sources.players.stale) out.push('Sleeper')
  if (projection.sources.values.stale) out.push('FantasyCalc')
  return out
}
