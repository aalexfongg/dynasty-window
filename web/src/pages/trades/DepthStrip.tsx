import type { DepthStatus, PositionDepth } from '../../api/types'
import { ordinal } from '../../lib/format'

const STATUS_NAMES: Record<DepthStatus, string> = { THIN: 'Thin', SOLID: 'Solid', STRONG: 'Strong', DEEP: 'Deep' }

/** Why a group got its status, in a few words, for the chip's description. */
function depthDetail(d: PositionDepth): string {
  const room = `${ordinal(d.leagueRank)}-best ${d.position} room`
  const backups = `${d.startableBackups} startable backup${d.startableBackups === 1 ? '' : 's'}`
  if (d.status === 'THIN' && d.weakestSlot) return `${room}, ${d.weakestSlot} below the league median`
  return `${room}, ${backups}`
}

/**
 * One chip per position group: thin (a buyer), solid, strong (a top room) or deep (a seller), with the room's
 * league rank. The status is always in the text, never only in color.
 */
export function DepthStrip({ depth, label }: { depth: PositionDepth[]; label: string }) {
  return (
    <ul className="depth-strip" aria-label={label}>
      {depth.map((d) => (
        <li key={d.position} className={`depth-chip depth-${d.status.toLowerCase()}`} title={depthDetail(d)}>
          <span className="depth-pos">{d.position}</span>
          <span className="depth-status">{STATUS_NAMES[d.status]}</span>
          <span className="depth-rank" aria-hidden="true">
            {ordinal(d.leagueRank)}
          </span>
          <span className="visually-hidden">: {depthDetail(d)}</span>
        </li>
      ))}
    </ul>
  )
}
