import type { TradeAsset, TradeSuggestion } from '../../api/types'
import { Pill, TeamAvatar, TierBadge } from '../../components/ui'
import { formatNumber } from '../../lib/format'
import { assetMeta, fairnessPercent, formatPct, sideValue } from '../../lib/trades'

/** Reasons shown before "More detail"; the rest (and the numbers behind them) are one tap away. */
const VISIBLE_REASONS = 3

/** One suggested trade: both sides, what each team gains, fairness, and the plain-English case for it. */
export function TradeCard({ trade, seasons }: { trade: TradeSuggestion; seasons: number[] }) {
  const headingId = `trade-${trade.id.replace(/[^a-zA-Z0-9]/g, '-')}`
  const shown = trade.reasons.slice(0, VISIBLE_REASONS)
  const more = trade.reasons.slice(VISIBLE_REASONS)
  return (
    <article className="card trade-card" aria-labelledby={headingId}>
      <header className="trade-card-head">
        <TeamAvatar name={trade.partnerTeamName} />
        <div className="trade-partner">
          <h3 id={headingId}>{trade.partnerTeamName}</h3>
          {trade.partnerOwnerName && <span className="muted small">{trade.partnerOwnerName}</span>}
        </div>
        <TierBadge tier={trade.partnerTier} size="sm" />
        <Pill tone="muted">{trade.shape}</Pill>
      </header>

      <div className="trade-sides">
        <Side title="You give" assets={trade.give} />
        <span className="trade-arrow" aria-hidden="true">
          ⇄
        </span>
        <Side title="You get" assets={trade.get} />
      </div>

      <dl className="trade-metrics">
        <Metric label="Your window" value={formatPct(trade.mine.changePct)} tone="up" />
        <Metric label="Their window" value={formatPct(trade.partner.changePct)} tone="up" />
        <Metric label="Fairness" value={`${fairnessPercent(trade.fairness.ratio)}%`} />
      </dl>

      <ul className="reasons">
        {shown.map((r) => (
          <li key={r}>{r}</li>
        ))}
      </ul>

      <details className="trade-more">
        <summary>More detail</summary>
        {more.length > 0 && (
          <ul className="reasons">
            {more.map((r) => (
              <li key={r}>{r}</li>
            ))}
          </ul>
        )}
        <table className="trade-seasons">
          <caption className="visually-hidden">Strength change by season</caption>
          <thead>
            <tr>
              <th scope="col">Season</th>
              <th scope="col">You</th>
              <th scope="col">Them</th>
            </tr>
          </thead>
          <tbody>
            {seasons.map((season, k) => (
              <tr key={season}>
                <th scope="row">{season}</th>
                <td>{signed(trade.mine.perSeasonChange[k])}</td>
                <td>{signed(trade.partner.perSeasonChange[k])}</td>
              </tr>
            ))}
          </tbody>
        </table>
        <p className="muted small">
          Market value: you send {formatNumber(trade.fairness.giveValue)}, you get {formatNumber(trade.fairness.getValue)}
          {trade.fairness.premium > 0 &&
            `; ${trade.fairness.bestAssetTo === 'you' ? 'you get' : 'they get'} the best asset, worth a ${formatNumber(
              trade.fairness.premium,
            )} consolidation premium`}
          {trade.fairness.waiverCredit > 0 &&
            `; ${trade.fairness.spotsFreedBy === 'you' ? 'you free' : 'they free'} ${
              trade.fairness.rosterSpots === 1 ? 'a roster spot' : `${trade.fairness.rosterSpots} roster spots`
            } for a waiver pickup, worth ${formatNumber(trade.fairness.waiverCredit)}`}
          .
        </p>
      </details>
    </article>
  )
}

function Side({ title, assets }: { title: string; assets: TradeAsset[] }) {
  return (
    <div className="trade-side">
      <h4 className="eyebrow">{title}</h4>
      <ul className="player-list">
        {assets.map((a) => (
          <li key={a.id} className="player-row">
            <span className={`slot${a.kind === 'PICK' ? ' slot-pick' : ''}`}>{a.kind === 'PICK' ? 'PICK' : a.position}</span>
            <span className="player-name">
              {a.name}
              <span className="block muted small">{assetMeta(a)}</span>
            </span>
            <span className="player-value">{formatNumber(a.marketValue)}</span>
          </li>
        ))}
      </ul>
      {assets.length > 1 && <p className="trade-side-total muted small">Total {formatNumber(sideValue(assets))}</p>}
    </div>
  )
}

function Metric({ label, value, tone }: { label: string; value: string; tone?: 'up' }) {
  return (
    <div className="trade-metric">
      <dt className="muted small">{label}</dt>
      <dd className={tone}>{value}</dd>
    </div>
  )
}

function signed(n: number | undefined): string {
  if (n === undefined) return '–'
  if (n === 0) return '0'
  return `${n > 0 ? '+' : '−'}${formatNumber(Math.abs(n))}`
}
