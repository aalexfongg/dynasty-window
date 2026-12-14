import { useMemo, useState, type ReactNode } from 'react'
import type { ProjectionResponse, TeamProjection } from '../../api/types'
import { RankDelta, TeamAvatar, TierBadge } from '../../components/ui'
import { formatNumber, formatStrength, ordinal } from '../../lib/format'
import { rankDelta, sortTeams, type SortDir, type SortKey } from '../../lib/projection'

/**
 * Every team's rank, label and strength per season. Your team is pinned first. The component renders a
 * sortable table and a stacked card list; a container query in CSS shows whichever fits the space.
 */
export function StandingsTable({ projection, userRosterId, onOpenTeam }: {
  projection: ProjectionResponse
  userRosterId?: number
  onOpenTeam: (team: TeamProjection) => void
}) {
  const [sort, setSort] = useState<{ key: SortKey; dir: SortDir }>({
    key: { column: 'season', seasonIndex: 0 },
    dir: 'desc',
  })

  const rows = useMemo(() => {
    const sorted = sortTeams(projection.teams, sort.key, sort.dir)
    const you = sorted.find((t) => t.rosterId === userRosterId)
    return you ? [you, ...sorted.filter((t) => t !== you)] : sorted
  }, [projection.teams, sort, userRosterId])

  const toggle = (key: SortKey, defaultDir: SortDir) =>
    setSort((cur) =>
      sameKey(cur.key, key) ? { key, dir: cur.dir === 'asc' ? 'desc' : 'asc' } : { key, dir: defaultDir },
    )
  const ariaSort = (key: SortKey) =>
    sameKey(sort.key, key) ? (sort.dir === 'asc' ? 'ascending' : 'descending') : 'none'

  const teamCount = projection.teams.length

  return (
    <section className="card standings" aria-labelledby="standings-heading">
      <div className="card-head">
        <div>
          <h2 id="standings-heading">Projected standings</h2>
          <p className="muted small">Tap a team to see its lineup, bench and picks.</p>
        </div>
      </div>

      <div className="standings-container">
        <div className="table-scroll">
          <table className="standings-table">
            <caption className="visually-hidden">
              Projected strength and rank for every team, {projection.seasons.join(', ')}
            </caption>
            <thead>
              <tr>
                <th scope="col" className="sticky-col" aria-sort={ariaSort({ column: 'team' })}>
                  <SortButton active={sameKey(sort.key, { column: 'team' })} dir={sort.dir} onClick={() => toggle({ column: 'team' }, 'asc')}>
                    Team
                  </SortButton>
                </th>
                <th scope="col" aria-sort={ariaSort({ column: 'tier' })}>
                  <SortButton active={sameKey(sort.key, { column: 'tier' })} dir={sort.dir} onClick={() => toggle({ column: 'tier' }, 'asc')}>
                    Window
                  </SortButton>
                </th>
                {projection.seasons.map((season, k) => {
                  const key: SortKey = { column: 'season', seasonIndex: k }
                  return (
                    <th key={season} scope="col" className="num" aria-sort={ariaSort(key)}>
                      <SortButton active={sameKey(sort.key, key)} dir={sort.dir} onClick={() => toggle(key, 'desc')}>
                        {season}
                      </SortButton>
                    </th>
                  )
                })}
              </tr>
            </thead>
            <tbody>
              {rows.map((team) => {
                const isYou = team.rosterId === userRosterId
                return (
                  <tr key={team.rosterId} className={isYou ? 'is-you' : undefined}>
                    <th scope="row" className="sticky-col">
                      <button type="button" className="team-cell" onClick={() => onOpenTeam(team)}>
                        <span className="rank-num">{team.seasons[0].rank}</span>
                        <TeamAvatar name={team.teamName} highlight={isYou} size={32} />
                        <span className="team-cell-text">
                          <span className="team-name">
                            {team.teamName}
                            {isYou && <span className="you-tag">You</span>}
                          </span>
                          {team.ownerName && <span className="muted small">@{team.ownerName}</span>}
                        </span>
                      </button>
                    </th>
                    <td>
                      <TierBadge tier={team.window.tier} label={team.window.label} size="sm" />
                    </td>
                    {team.seasons.map((s, k) => (
                      <td key={s.season} className="num">
                        <span className="strength" title={formatNumber(s.strength)}>
                          {formatStrength(s.strength)}
                        </span>
                        <span className="season-rank">
                          {ordinal(s.rank)}
                          <RankDelta delta={rankDelta(team, k)} />
                        </span>
                      </td>
                    ))}
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>

        <ol className="standings-cards" aria-label="Projected standings">
          {rows.map((team) => {
            const isYou = team.rosterId === userRosterId
            return (
              <li key={team.rosterId}>
                <button type="button" className={`standing-card${isYou ? ' is-you' : ''}`} onClick={() => onOpenTeam(team)}>
                  <span className="standing-card-top">
                    <span className="rank-big" aria-label={`Rank ${team.seasons[0].rank} of ${teamCount}`}>
                      {team.seasons[0].rank}
                    </span>
                    <TeamAvatar name={team.teamName} highlight={isYou} />
                    <span className="team-cell-text">
                      <span className="team-name">
                        {team.teamName}
                        {isYou && <span className="you-tag">You</span>}
                      </span>
                      <TierBadge tier={team.window.tier} label={team.window.label} size="sm" />
                    </span>
                  </span>
                  <span className="season-strip">
                    {team.seasons.map((s, k) => (
                      <span key={s.season} className="season-cell">
                        <span className="muted small">{s.season}</span>
                        <span className="season-rank">
                          {ordinal(s.rank)}
                          <RankDelta delta={rankDelta(team, k)} />
                        </span>
                        <span className="muted small">{formatStrength(s.strength)}</span>
                      </span>
                    ))}
                  </span>
                </button>
              </li>
            )
          })}
        </ol>
      </div>
    </section>
  )
}

function sameKey(a: SortKey, b: SortKey): boolean {
  return a.column === b.column && (a.seasonIndex ?? 0) === (b.seasonIndex ?? 0)
}

function SortButton({ active, dir, onClick, children }: {
  active: boolean
  dir: SortDir
  onClick: () => void
  children: ReactNode
}) {
  return (
    <button type="button" className={`sort-button${active ? ' is-active' : ''}`} onClick={onClick}>
      {children}
      <span className="sort-arrow" aria-hidden="true">
        {active ? (dir === 'asc' ? '↑' : '↓') : '↕'}
      </span>
    </button>
  )
}
