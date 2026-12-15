import { Link, useSearchParams } from 'react-router'

/** Switches between a league's projector and trade ideas, keeping ?user= (and ?team=) so "your team" carries over. */
export function LeagueTabs({ leagueId, active }: { leagueId: string; active: 'projector' | 'trades' }) {
  const [params] = useSearchParams()
  const query = params.toString() ? `?${params.toString()}` : ''
  const base = `/leagues/${encodeURIComponent(leagueId)}`
  return (
    <nav className="segmented league-tabs" aria-label="League views">
      <Link to={`${base}${query}`} className={active === 'projector' ? 'is-active' : ''} aria-current={active === 'projector' ? 'page' : undefined}>
        Window projector
      </Link>
      <Link to={`${base}/trades${query}`} className={active === 'trades' ? 'is-active' : ''} aria-current={active === 'trades' ? 'page' : undefined}>
        Trade ideas
      </Link>
    </nav>
  )
}
