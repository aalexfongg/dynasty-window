import type { Freshness, ProjectionResponse } from '../api/types'
import { currentAgeSeconds, formatAge } from '../lib/format'
import { staleSources } from '../lib/projection'
import { Notice } from './ui'

/**
 * Calm banners above the projection: one when a source was down and cached data is shown (with its age),
 * and one when the league's format had to be approximated to find market values.
 */
export function ProjectionNotices({ projection, now }: { projection: ProjectionResponse; now?: number }) {
  const stale = staleSources(projection)
  const { approximations } = projection.valueFormat
  return (
    <>
      {stale.length > 0 && (
        <Notice tone="warning" title="Showing saved data">
          {stale.map((source) => (
            <p key={source}>{staleMessage(source, projection, now)}</p>
          ))}
        </Notice>
      )}
      {approximations.length > 0 && (
        <Notice tone="info" title="Values are approximate for this league">
          <ul className="plain-list">
            {approximations.map((a) => (
              <li key={a}>{a}</li>
            ))}
          </ul>
          <p className="muted">
            {projection.valueSource} values come from the closest standard format, so treat small gaps as ties.
          </p>
        </Notice>
      )}
    </>
  )
}

function staleMessage(source: 'Sleeper' | 'FantasyCalc', p: ProjectionResponse, now?: number): string {
  if (source === 'FantasyCalc') {
    return `Showing values from ${formatAge(currentAgeSeconds(p.sources.values, now))}; ${p.valueSource} is unavailable.`
  }
  const sleeper = [p.sources.league, p.sources.players].filter((f) => f.stale)
  const oldest = Math.max(...sleeper.map((f) => currentAgeSeconds(f, now)))
  return `Showing league data from ${formatAge(oldest)}; Sleeper is unavailable.`
}

/** Footer credit for the value source plus how old the data is. Required wherever values are shown. */
export function DataFooter({ freshness, valueSource = 'FantasyCalc', now }: {
  freshness?: Freshness
  valueSource?: string
  now?: number
}) {
  return (
    <footer className="data-footer">
      <p>
        Values from{' '}
        <a href="https://www.fantasycalc.com" target="_blank" rel="noreferrer">
          {valueSource}
        </a>
        , based on real dynasty trades. League data from{' '}
        <a href="https://sleeper.com" target="_blank" rel="noreferrer">
          Sleeper
        </a>
        .
      </p>
      {freshness && (
        <p className="muted">
          <time dateTime={freshness.asOf} title={new Date(freshness.asOf).toLocaleString()}>
            Data updated {formatAge(currentAgeSeconds(freshness, now))}
          </time>
          {freshness.stale && ' (saved copy)'}
        </p>
      )}
      <p className="muted small">Not affiliated with Sleeper or FantasyCalc.</p>
    </footer>
  )
}
