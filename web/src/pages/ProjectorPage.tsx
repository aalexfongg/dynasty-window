import { useEffect, useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router'
import { ApiError } from '../api/client'
import { useProjection } from '../api/queries'
import type { TeamProjection } from '../api/types'
import { DataFooter, ProjectionNotices } from '../components/DataStatus'
import { AssistantLauncher } from '../components/Assistant'
import { LeagueTabs } from '../components/LeagueTabs'
import { Notice, Pill, Skeleton } from '../components/ui'
import { describeFormat } from '../lib/format'
import { withViewTransition } from '../lib/motion'
import { findUserTeam } from '../lib/projection'
import { loadLastVisit, saveLastVisit } from '../lib/storage'
import { HeroCard } from './projector/HeroCard'
import { StandingsTable } from './projector/StandingsTable'
import { TeamDetailSheet } from './projector/TeamDetail'
import { WindowChart } from './projector/WindowChart'

export default function ProjectorPage() {
  const { leagueId = '' } = useParams()
  const [params] = useSearchParams()
  const last = loadLastVisit()
  // The picker passes ?user=; a bookmarked link without it falls back to the last user on this device.
  const userId = params.get('user') ?? last.userId
  const query = useProjection(leagueId)
  const [openTeam, setOpenTeam] = useState<TeamProjection | null>(null)
  const [hovered, setHovered] = useState<number | null>(null)
  const [pinned, setPinned] = useState<number | null>(null)

  useEffect(() => {
    if (query.data) saveLastVisit({ leagueId, leagueName: query.data.leagueName })
  }, [leagueId, query.data])

  const title = query.data?.leagueName ?? (last.leagueId === leagueId ? last.leagueName : undefined)

  return (
    <div className="page projector-page">
      <div className="page-head">
        <Link to="/" viewTransition className="back-link">
          ← Leagues
        </Link>
        <h1 className="page-title" style={{ viewTransitionName: `league-${leagueId}` }}>
          {title ?? <Skeleton width={220} height={28} />}
        </h1>
        <div className="page-meta">
          <LeagueTabs leagueId={leagueId} active="projector" />
          {query.data && <Pill>{describeFormat(query.data.valueFormat)}</Pill>}
          {query.data && (
            <Pill>
              {query.data.seasons[0]}–{query.data.seasons[query.data.seasons.length - 1]}
            </Pill>
          )}
        </div>
      </div>

      {query.isPending && <ProjectorSkeleton />}

      {query.isError && (
        <Notice
          tone="error"
          title={query.error instanceof ApiError && query.error.isNotFound ? 'League not found' : "Couldn't load the projection"}
          action={
            <button type="button" className="button button-ghost" onClick={() => void query.refetch()}>
              Retry
            </button>
          }
        >
          {query.error.message}
        </Notice>
      )}

      {query.data &&
        (() => {
          const projection = query.data
          const you = findUserTeam(projection, userId)
          const open = (team: TeamProjection) => withViewTransition(() => setOpenTeam(team))
          return (
            <>
              <ProjectionNotices projection={projection} />
              <div className="projector-grid">
                {you ? (
                  <HeroCard team={you} teamCount={projection.teams.length} onOpen={() => open(you)} />
                ) : (
                  <Notice tone="info" title="Which team is yours?">
                    Open this league from the <Link to="/">league picker</Link> to pin and highlight your team.
                  </Notice>
                )}
                <WindowChart
                  projection={projection}
                  userRosterId={you?.rosterId}
                  focused={hovered ?? pinned}
                  pinned={pinned}
                  onHover={setHovered}
                  onPin={setPinned}
                />
              </div>
              <StandingsTable projection={projection} userRosterId={you?.rosterId} onOpenTeam={open} />
              <TeamDetailSheet
                team={openTeam}
                projection={projection}
                isYou={!!openTeam && openTeam.rosterId === you?.rosterId}
                onClose={() => setOpenTeam(null)}
              />
              <AssistantLauncher leagueId={leagueId} rosterId={you?.rosterId} />
            </>
          )
        })()}

      <DataFooter freshness={query.data?.freshness} valueSource={query.data?.valueSource} />
    </div>
  )
}

function ProjectorSkeleton() {
  return (
    <div aria-busy="true" aria-label="Loading projection">
      <div className="projector-grid">
        <div className="hero-card glass">
          <div className="hero-top">
            <Skeleton width={48} height={48} radius={14} />
            <div className="hero-title">
              <Skeleton width={80} height={12} />
              <Skeleton width={160} height={24} />
            </div>
            <Skeleton width={64} height={40} />
          </div>
          <Skeleton width={180} height={28} radius={999} />
          <Skeleton width="100%" height={14} />
          <Skeleton width="85%" height={14} />
        </div>
        <div className="card chart-card">
          <Skeleton width={160} height={22} />
          <div className="chart-frame">
            <Skeleton width="100%" height="100%" radius={12} />
          </div>
        </div>
      </div>
      <div className="card standings">
        <Skeleton width={200} height={22} />
        {Array.from({ length: 6 }, (_, i) => (
          <div key={i} className="skeleton-row">
            <Skeleton width={24} height={24} />
            <Skeleton width={32} height={32} radius={10} />
            <Skeleton width="40%" height={16} />
            <Skeleton width="20%" height={16} />
          </div>
        ))}
      </div>
    </div>
  )
}
