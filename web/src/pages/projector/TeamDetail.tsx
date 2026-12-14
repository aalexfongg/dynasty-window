import { useState } from 'react'
import type { ProjectedPlayer, ProjectionResponse, TeamProjection } from '../../api/types'
import { BottomSheet } from '../../components/BottomSheet'
import { TeamAvatar, TierBadge } from '../../components/ui'
import { formatNumber, ordinal } from '../../lib/format'

const SLOT_NAMES: Record<string, string> = {
  SUPER_FLEX: 'SF',
  WRRB_FLEX: 'W/R',
  REC_FLEX: 'W/T',
  IDP_FLEX: 'IDP',
}

/** A team's optimal lineup, bench and counted picks for one season, in a bottom sheet. */
export function TeamDetailSheet({ team, projection, isYou, onClose }: {
  team: TeamProjection | null
  projection: ProjectionResponse
  isYou: boolean
  onClose: () => void
}) {
  const [seasonIndex, setSeasonIndex] = useState(0)
  const [showAllBench, setShowAllBench] = useState(false)
  const s = team?.seasons[seasonIndex]

  return (
    <BottomSheet
      open={!!team}
      onClose={() => {
        setSeasonIndex(0)
        setShowAllBench(false)
        onClose()
      }}
      title={
        team && (
          <span className="sheet-team">
            <TeamAvatar name={team.teamName} highlight={isYou} />
            <span>
              {team.teamName}
              {isYou && <span className="you-tag">You</span>}
              {team.ownerName && <span className="muted small block">@{team.ownerName}</span>}
            </span>
          </span>
        )
      }
      headerExtra={
        team && (
          <div className="segmented segmented-wide" role="group" aria-label="Season">
            {team.seasons.map((season, k) => (
              <button
                key={season.season}
                type="button"
                aria-pressed={k === seasonIndex}
                className={k === seasonIndex ? 'is-active' : undefined}
                onClick={() => setSeasonIndex(k)}
              >
                {season.season}
              </button>
            ))}
          </div>
        )
      }
    >
      {team && s && (
        <>
          <div className="detail-summary">
            <div>
              <span className="rank-big">{ordinal(s.rank)}</span>
              <span className="muted small block">of {projection.teams.length} in {s.season}</span>
            </div>
            <TierBadge tier={s.tier} />
          </div>
          {seasonIndex === 0 && (
            <ul className="reasons">
              {team.window.reasons.map((r) => (
                <li key={r}>{r}</li>
              ))}
            </ul>
          )}

          <dl className="value-split">
            <div>
              <dt>Starters</dt>
              <dd>{formatNumber(s.starterValue)}</dd>
            </div>
            <div>
              <dt>Bench ×{projection.weights.bench}</dt>
              <dd>{formatNumber(s.benchValue)}</dd>
            </div>
            <div>
              <dt>Picks ×{projection.weights.picks}</dt>
              <dd>{formatNumber(s.pickValue)}</dd>
            </div>
            <div className="value-split-total">
              <dt>Strength</dt>
              <dd>{formatNumber(s.strength)}</dd>
            </div>
          </dl>

          <h3 className="detail-heading">
            Optimal lineup
            {s.averageStarterAge != null && (
              <span className="muted small"> · avg age {s.averageStarterAge.toFixed(1)}</span>
            )}
          </h3>
          <ul className="player-list">
            {s.starters.map((spot, i) => (
              <li key={`${spot.slot}-${i}`} className="player-row">
                <span className={`slot slot-${spot.slot.toLowerCase()}`}>{SLOT_NAMES[spot.slot] ?? spot.slot}</span>
                {spot.player ? <PlayerCells player={spot.player} /> : <span className="muted">Empty: no eligible player</span>}
              </li>
            ))}
          </ul>

          <h3 className="detail-heading">Bench</h3>
          {s.bench.length === 0 ? (
            <p className="muted">No bench players with value.</p>
          ) : (
            <>
              <ul className="player-list">
                {(showAllBench ? s.bench : s.bench.slice(0, 6)).map((p) => (
                  <li key={p.playerId} className="player-row">
                    <span className={`slot slot-${p.position.toLowerCase()}`}>{p.position}</span>
                    <PlayerCells player={p} />
                  </li>
                ))}
              </ul>
              {s.bench.length > 6 && (
                <button type="button" className="button button-ghost button-small" onClick={() => setShowAllBench(!showAllBench)}>
                  {showAllBench ? 'Show fewer' : `Show all ${s.bench.length}`}
                </button>
              )}
            </>
          )}

          <h3 className="detail-heading">Draft picks counted in {s.season}</h3>
          {s.picks.length === 0 ? (
            <p className="muted">
              {seasonIndex === 0
                ? 'Picks count from the season of their draft, so none count yet.'
                : 'No picks from drafts before this season.'}
            </p>
          ) : (
            <ul className="player-list">
              {s.picks.map((pick) => (
                <li key={`${pick.season}-${pick.round}-${pick.originalRosterId}`} className="player-row">
                  <span className="slot slot-pick">R{pick.round}</span>
                  <span className="player-name">
                    {pick.label}
                    {pick.originalRosterId !== team.rosterId && (
                      <span className="muted small block">via {teamName(projection, pick.originalRosterId)}</span>
                    )}
                  </span>
                  <span className="player-value">{formatNumber(pick.value)}</span>
                </li>
              ))}
            </ul>
          )}
        </>
      )}
    </BottomSheet>
  )
}

function teamName(p: ProjectionResponse, rosterId: number): string {
  return p.teams.find((t) => t.rosterId === rosterId)?.teamName ?? `roster ${rosterId}`
}

function PlayerCells({ player }: { player: ProjectedPlayer }) {
  const change = player.projectedValue - player.marketValue
  const pct = player.marketValue > 0 ? Math.round((change / player.marketValue) * 100) : 0
  return (
    <>
      <span className="player-name">
        {player.name}
        <span className="muted small block">
          {player.position}
          {player.nflTeam ? ` · ${player.nflTeam}` : ''}
          {player.age != null ? ` · ${player.age.toFixed(1)} yrs` : ''}
        </span>
      </span>
      <span className="player-value">
        {formatNumber(player.projectedValue)}
        {pct !== 0 && (
          <span
            className={`value-change ${pct > 0 ? 'up' : 'down'}`}
            title={`Today's market value ${formatNumber(player.marketValue)}, adjusted for age`}
          >
            {pct > 0 ? '+' : ''}
            {pct}%
          </span>
        )}
      </span>
    </>
  )
}
