import { useEffect, useMemo, useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router'
import { ApiError } from '../api/client'
import { useProjection, useTrades } from '../api/queries'
import type { Position, TradesResponse, WindowTier } from '../api/types'
import { DataFooter, ProjectionNotices } from '../components/DataStatus'
import { Notice, Pill, Skeleton, TeamAvatar, TierBadge } from '../components/ui'
import { TIER_NAMES, describeFormat } from '../lib/format'
import { findUserTeam } from '../lib/projection'
import { loadLastVisit, saveLastVisit } from '../lib/storage'
import {
  NO_FILTERS,
  TRADE_POSITIONS,
  type TradeFilters,
  countByPartner,
  filterSuggestions,
  partners,
  yourTeam,
} from '../lib/trades'
import { AssistantLauncher } from '../components/Assistant'
import { LeagueTabs } from '../components/LeagueTabs'
import { DepthStrip } from './trades/DepthStrip'
import { TradeCard } from './trades/TradeCard'

const TIERS: WindowTier[] = ['CONTENDER', 'FRINGE', 'RETOOL', 'REBUILD']

export default function TradesPage() {
  const { leagueId = '' } = useParams()
  const [params, setParams] = useSearchParams()
  const last = loadLastVisit()
  const userId = params.get('user') ?? last.userId
  const teamParam = params.get('team')
  const projection = useProjection(leagueId)

  // Your roster: an explicit ?team= wins, otherwise the team you own in this league.
  const owned = projection.data ? findUserTeam(projection.data, userId) : undefined
  const rosterId = teamParam ? Number(teamParam) : owned?.rosterId
  const trades = useTrades(leagueId, rosterId)

  useEffect(() => {
    if (projection.data) saveLastVisit({ leagueId, leagueName: projection.data.leagueName })
  }, [leagueId, projection.data])

  const title = projection.data?.leagueName ?? (last.leagueId === leagueId ? last.leagueName : undefined)
  const error = projection.error ?? trades.error

  return (
    <div className="page trades-page">
      <div className="page-head">
        <Link to="/" viewTransition className="back-link">
          ← Leagues
        </Link>
        <h1 className="page-title" style={{ viewTransitionName: `league-${leagueId}` }}>
          {title ?? <Skeleton width={220} height={28} />}
        </h1>
        <div className="page-meta">
          <LeagueTabs leagueId={leagueId} active="trades" />
          {projection.data && <Pill>{describeFormat(projection.data.valueFormat)}</Pill>}
        </div>
      </div>

      {error && (
        <Notice
          tone="error"
          title={error instanceof ApiError && error.isNotFound ? 'League or team not found' : "Couldn't load trade ideas"}
          action={
            <button
              type="button"
              className="button button-ghost"
              onClick={() => void (projection.error ? projection.refetch() : trades.refetch())}
            >
              Retry
            </button>
          }
        >
          {error.message}
        </Notice>
      )}

      {projection.data && rosterId === undefined && (
        <Notice tone="info" title="Which team is yours?">
          <label className="field-label" htmlFor="your-team">
            Pick your team to see trades built around it.
          </label>
          <select
            id="your-team"
            className="select"
            defaultValue=""
            onChange={(e) => setParams((p) => ({ ...Object.fromEntries(p), team: e.target.value }))}
          >
            <option value="" disabled>
              Choose a team
            </option>
            {projection.data.teams.map((t) => (
              <option key={t.rosterId} value={t.rosterId}>
                {t.teamName}
              </option>
            ))}
          </select>
        </Notice>
      )}

      {(projection.isPending || (rosterId !== undefined && trades.isPending)) && !error && <TradesSkeleton />}

      {trades.data && <TradesView trades={trades.data} />}

      <DataFooter freshness={trades.data?.freshness} valueSource={trades.data?.valueSource} />
      {projection.data && <AssistantLauncher leagueId={leagueId} rosterId={rosterId} />}
    </div>
  )
}

function TradesView({ trades }: { trades: TradesResponse }) {
  const [filters, setFilters] = useState<TradeFilters>(NO_FILTERS)
  const you = yourTeam(trades)
  const mates = useMemo(() => partners(trades), [trades])
  const counts = useMemo(() => countByPartner(trades.suggestions), [trades])
  const visible = filterSuggestions(trades.suggestions, filters)
  const bestFits = mates.filter((t) => t.fitWithYou > 0 && counts.has(t.rosterId)).slice(0, 3)
  const set = (patch: Partial<TradeFilters>) => setFilters((f) => ({ ...f, ...patch }))

  return (
    <>
      <ProjectionNotices projection={trades} />
      {!trades.history.complete && (
        <Notice tone="info" title="Partial trade history">
          Manager profiles use trades from {trades.history.seasons.join(', ') || 'no seasons'}; older seasons of this league
          couldn&apos;t be loaded.
        </Notice>
      )}

      <div className="trades-grid">
        {you && (
          <section className="card trades-you" aria-labelledby="trades-you-heading">
            <div className="trades-you-top">
              <TeamAvatar name={you.teamName} highlight size={44} />
              <div className="hero-title">
                <p className="eyebrow">Your team</p>
                <h2 id="trades-you-heading">{you.teamName}</h2>
              </div>
              <TierBadge tier={you.window.tier} label={you.window.label} size="sm" />
            </div>
            <DepthStrip depth={you.depth} label="Your depth by position" />
            <p className="muted small">
              Each position shows how your room ranks in the league. Thin groups are where you buy, deep groups are where
              you can sell, and strong groups are top rooms with little to spare. Every trade below raises both
              teams&apos; window-weighted strength.
            </p>
          </section>
        )}

        {bestFits.length > 0 && (
          <section className="card" aria-labelledby="fits-heading">
            <div className="section-head">
              <h2 id="fits-heading">Best-fit partners</h2>
            </div>
            <ul className="fit-list">
              {bestFits.map((t) => (
                <li key={t.rosterId}>
                  <button
                    type="button"
                    className={`fit-chip${filters.partner === t.rosterId ? ' is-active' : ''}`}
                    aria-pressed={filters.partner === t.rosterId}
                    onClick={() => set({ partner: filters.partner === t.rosterId ? null : t.rosterId })}
                  >
                    <span className="fit-chip-top">
                      <TeamAvatar name={t.teamName} size={28} />
                      <span className="team-name">{t.teamName}</span>
                      <TierBadge tier={t.window.tier} size="sm" />
                    </span>
                    <DepthStrip depth={t.depth} label={`${t.teamName} depth by position`} />
                    {t.profile?.highlights[0] && <span className="muted small">{t.profile.highlights[0]}</span>}
                  </button>
                </li>
              ))}
            </ul>
          </section>
        )}
      </div>

      <section className="card trade-filters" aria-label="Filter trades">
        <label className="filter">
          <span className="eyebrow">Partner</span>
          <select
            className="select"
            value={filters.partner ?? ''}
            onChange={(e) => set({ partner: e.target.value === '' ? null : Number(e.target.value) })}
          >
            <option value="">Everyone</option>
            {mates.map((t) => (
              <option key={t.rosterId} value={t.rosterId}>
                {t.teamName} ({counts.get(t.rosterId) ?? 0})
              </option>
            ))}
          </select>
        </label>
        <FilterGroup<Position>
          label="Position"
          options={TRADE_POSITIONS.map((p) => ({ value: p, label: p }))}
          value={filters.position}
          onChange={(position) => set({ position })}
        />
        <FilterGroup<WindowTier>
          label="Their window"
          options={TIERS.map((t) => ({ value: t, label: TIER_NAMES[t] }))}
          value={filters.window}
          onChange={(window) => set({ window })}
        />
      </section>

      <section aria-labelledby="ideas-heading" className="trade-list-section">
        <div className="section-head">
          <h2 id="ideas-heading">Trade ideas</h2>
          <span className="muted small" aria-live="polite">
            {visible.length} of {trades.suggestions.length}
          </span>
        </div>
        {visible.length === 0 ? (
          <Notice tone="info" title={trades.suggestions.length === 0 ? 'No win-win trades right now' : 'Nothing matches'}>
            {trades.suggestions.length === 0
              ? "No trade we can find helps both your window and a partner's. That usually means your depth and theirs don't line up yet."
              : 'Try clearing a filter.'}
            {trades.suggestions.length > 0 && (
              <button type="button" className="button button-ghost button-small" onClick={() => setFilters(NO_FILTERS)}>
                Clear filters
              </button>
            )}
          </Notice>
        ) : (
          <div className="trade-list">
            {visible.map((t) => (
              <TradeCard key={t.id} trade={t} seasons={trades.seasons} />
            ))}
          </div>
        )}
      </section>
    </>
  )
}

function FilterGroup<T extends string>({ label, options, value, onChange }: {
  label: string
  options: { value: T; label: string }[]
  value: T | null
  onChange: (value: T | null) => void
}) {
  return (
    <div className="filter" role="group" aria-label={label}>
      <span className="eyebrow" aria-hidden="true">
        {label}
      </span>
      <div className="segmented segmented-scroll">
        <button type="button" className={value === null ? 'is-active' : ''} aria-pressed={value === null} onClick={() => onChange(null)}>
          All
        </button>
        {options.map((o) => (
          <button
            key={o.value}
            type="button"
            className={value === o.value ? 'is-active' : ''}
            aria-pressed={value === o.value}
            onClick={() => onChange(o.value)}
          >
            {o.label}
          </button>
        ))}
      </div>
    </div>
  )
}

function TradesSkeleton() {
  return (
    <div aria-busy="true" aria-label="Loading trade ideas" className="trade-list">
      {Array.from({ length: 3 }, (_, i) => (
        <div key={i} className="card trade-card">
          <div className="trade-card-head">
            <Skeleton width={36} height={36} radius={12} />
            <Skeleton width="40%" height={18} />
          </div>
          <Skeleton width="100%" height={72} radius={12} />
          <Skeleton width="80%" height={14} />
          <Skeleton width="60%" height={14} />
        </div>
      ))}
    </div>
  )
}
