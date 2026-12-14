import { useEffect, useId, useState, type FormEvent } from 'react'
import { Link } from 'react-router'
import { ApiError } from '../api/client'
import { useUserLeagues } from '../api/queries'
import type { LeagueSummary, UserLeaguesResponse } from '../api/types'
import { DataFooter } from '../components/DataStatus'
import { Notice, Pill, Skeleton } from '../components/ui'
import { loadLastVisit, saveLastVisit } from '../lib/storage'
import { validateUsername } from '../lib/validation'

export default function LeaguePickerPage() {
  const last = loadLastVisit()
  const [input, setInput] = useState(last.username ?? '')
  const [submitted, setSubmitted] = useState<string | null>(last.username ?? null)
  const [fieldError, setFieldError] = useState<string | null>(null)
  const inputId = useId()
  const errorId = useId()
  const query = useUserLeagues(submitted)

  // Remember a username once Sleeper confirms it, so the next visit loads these leagues straight away.
  useEffect(() => {
    if (query.data) saveLastVisit({ username: query.data.user.username, userId: query.data.user.userId })
  }, [query.data])

  const onSubmit = (e: FormEvent) => {
    e.preventDefault()
    const error = validateUsername(input)
    setFieldError(error)
    if (error) return
    const username = input.trim()
    setSubmitted(username)
    if (username === submitted) void query.refetch()
  }

  const notFound = query.error instanceof ApiError && query.error.isNotFound
  const shownError = fieldError ?? (notFound ? `No Sleeper user named “${submitted}”. Check the spelling.` : null)

  return (
    <div className="page picker-page">
      <section className="picker-hero">
        <p className="eyebrow">Dynasty Window</p>
        <h1 className="display">Know your window. Then trade into it.</h1>
        <p className="lede">
          See every team&apos;s projected strength for this season and the next two, ranked and labeled
          Contender, Fringe, Retool or Rebuild.
        </p>
      </section>

      <form className="username-form glass" onSubmit={onSubmit} noValidate>
        <label htmlFor={inputId} className="field-label">
          Sleeper username
        </label>
        <div className="field-row">
          <input
            id={inputId}
            className={`text-input${shownError ? ' text-input-invalid' : ''}`}
            value={input}
            onChange={(e) => {
              setInput(e.target.value)
              if (fieldError) setFieldError(validateUsername(e.target.value))
            }}
            onBlur={() => input && setFieldError(validateUsername(input))}
            autoComplete="username"
            autoCapitalize="none"
            autoCorrect="off"
            spellCheck={false}
            enterKeyHint="go"
            placeholder="e.g. dynastyking"
            aria-invalid={!!shownError}
            aria-describedby={shownError ? errorId : undefined}
          />
          <button type="submit" className="button button-primary" disabled={query.isFetching}>
            {query.isFetching ? 'Finding…' : 'Find leagues'}
          </button>
        </div>
        {shownError && (
          <p id={errorId} className="field-error" role="alert">
            {shownError}
          </p>
        )}
      </form>

      {submitted && !notFound && <LeagueResults query={query} lastLeagueId={last.leagueId} />}

      <DataFooter freshness={query.data?.freshness} />
    </div>
  )
}

function LeagueResults({ query, lastLeagueId }: {
  query: ReturnType<typeof useUserLeagues>
  lastLeagueId?: string
}) {
  if (query.isPending) return <LeagueListSkeleton />
  if (query.isError) {
    return (
      <Notice
        tone="error"
        title="Couldn't load leagues"
        action={
          <button type="button" className="button button-ghost" onClick={() => void query.refetch()}>
            Retry
          </button>
        }
      >
        {query.error.message}
      </Notice>
    )
  }
  return <LeagueList data={query.data} lastLeagueId={lastLeagueId} />
}

function LeagueList({ data, lastLeagueId }: { data: UserLeaguesResponse; lastLeagueId?: string }) {
  // The next tap is almost always a league, so fetch the projector's code (and its chart library) now.
  useEffect(() => {
    void import('./ProjectorPage')
  }, [])
  const dynasty = data.leagues.filter((l) => l.dynasty)
  const other = data.leagues.filter((l) => !l.dynasty)
  const remember = (league: LeagueSummary) =>
    saveLastVisit({
      username: data.user.username,
      userId: data.user.userId,
      leagueId: league.leagueId,
      leagueName: league.name,
    })

  return (
    <section className="league-results" aria-labelledby="leagues-heading">
      <div className="section-head">
        <h2 id="leagues-heading">
          {data.user.displayName}&apos;s {data.season} leagues
        </h2>
        <span className="muted">{data.leagues.length} total</span>
      </div>
      {data.leagues.length === 0 && (
        <Notice tone="info" title="No leagues this season">
          Sleeper has no {data.season} NFL leagues for this user yet.
        </Notice>
      )}
      {data.leagues.length > 0 && dynasty.length === 0 && (
        <Notice tone="info" title="No dynasty leagues found">
          Window projections are built for dynasty leagues, where rosters carry over. You can still open a
          redraft league below.
        </Notice>
      )}
      <ul className="league-grid">
        {[...dynasty, ...other].map((league) => (
          <li key={league.leagueId}>
            <LeagueCard
              league={league}
              userId={data.user.userId}
              last={league.leagueId === lastLeagueId}
              onOpen={() => remember(league)}
            />
          </li>
        ))}
      </ul>
    </section>
  )
}

function LeagueCard({ league, userId, last, onOpen }: {
  league: LeagueSummary
  userId: string
  last: boolean
  onOpen: () => void
}) {
  return (
    <Link
      to={`/leagues/${league.leagueId}?user=${encodeURIComponent(userId)}`}
      viewTransition
      onClick={onOpen}
      className={`league-card${league.dynasty ? '' : ' league-card-redraft'}`}
    >
      <span className="league-card-title" style={{ viewTransitionName: `league-${league.leagueId}` }}>
        {league.name}
      </span>
      <span className="league-card-meta">
        {league.dynasty ? <Pill tone="accent">Dynasty</Pill> : <Pill tone="muted">Redraft</Pill>}
        <Pill>{league.superflex ? 'Superflex' : '1QB'}</Pill>
        <Pill>{league.totalRosters} teams</Pill>
        {last && <span className="league-card-last">Last opened</span>}
      </span>
      <span className="league-card-arrow" aria-hidden="true">
        →
      </span>
    </Link>
  )
}

function LeagueListSkeleton() {
  return (
    <section className="league-results" aria-busy="true" aria-label="Loading leagues">
      <div className="section-head">
        <Skeleton width={200} height={22} />
      </div>
      <ul className="league-grid">
        {[0, 1, 2].map((i) => (
          <li key={i}>
            <div className="league-card league-card-skeleton">
              <Skeleton width="70%" height={20} />
              <span className="league-card-meta">
                <Skeleton width={64} height={22} radius={999} />
                <Skeleton width={56} height={22} radius={999} />
                <Skeleton width={70} height={22} radius={999} />
              </span>
            </div>
          </li>
        ))}
      </ul>
    </section>
  )
}
