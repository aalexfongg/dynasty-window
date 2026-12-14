import type { TeamProjection } from '../../api/types'
import { RankDelta, TeamAvatar, TierBadge } from '../../components/ui'
import { ordinal } from '../../lib/format'
import { rankDelta } from '../../lib/projection'

/** Your team at a glance: label, this season's rank, the reasons behind the label, and the three-season path. */
export function HeroCard({ team, teamCount, onOpen }: { team: TeamProjection; teamCount: number; onOpen: () => void }) {
  const now = team.seasons[0]
  return (
    <section className={`hero-card glass tier-glow-${team.window.tier.toLowerCase()}`} aria-labelledby="hero-heading">
      <div className="hero-top">
        <TeamAvatar name={team.teamName} highlight size={48} />
        <div className="hero-title">
          <p className="eyebrow">Your team</p>
          <h2 id="hero-heading">{team.teamName}</h2>
        </div>
        <div className="hero-rank">
          <span className="rank-huge">{ordinal(now.rank)}</span>
          <span className="muted small">
            of {teamCount} in {now.season}
          </span>
        </div>
      </div>

      <TierBadge tier={team.window.tier} label={team.window.label} />

      <ul className="reasons">
        {team.window.reasons.map((r) => (
          <li key={r}>{r}</li>
        ))}
      </ul>

      <div className="hero-footer">
        <ol className="season-strip" aria-label="Projected rank by season">
          {team.seasons.map((s, k) => (
            <li key={s.season} className="season-cell">
              <span className="muted small">{s.season}</span>
              <span className="season-rank">
                {ordinal(s.rank)}
                <RankDelta delta={rankDelta(team, k)} />
              </span>
            </li>
          ))}
        </ol>
        <button type="button" className="button button-primary" onClick={onOpen}>
          See lineup
        </button>
      </div>
    </section>
  )
}
