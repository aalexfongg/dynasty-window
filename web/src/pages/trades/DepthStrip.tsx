import type { DepthStatus, PositionDepth } from '../../api/types'

const STATUS_NAMES: Record<DepthStatus, string> = { THIN: 'Thin', SOLID: 'Solid', DEEP: 'Deep' }

/** Why a group got its status, in a few words, for the chip's description. */
function depthDetail(d: PositionDepth): string {
  const backups = `${d.startableBackups} startable backup${d.startableBackups === 1 ? '' : 's'}`
  if (d.status === 'THIN') return d.weakestSlot ? `${d.weakestSlot} below the league median, ${backups}` : `no startable backup`
  return backups
}

/** One chip per position group: thin (a buyer), solid, or deep (a seller). The status is always in the text. */
export function DepthStrip({ depth, label }: { depth: PositionDepth[]; label: string }) {
  return (
    <ul className="depth-strip" aria-label={label}>
      {depth.map((d) => (
        <li key={d.position} className={`depth-chip depth-${d.status.toLowerCase()}`} title={depthDetail(d)}>
          <span className="depth-pos">{d.position}</span>
          <span className="depth-status">{STATUS_NAMES[d.status]}</span>
          <span className="visually-hidden">: {depthDetail(d)}</span>
        </li>
      ))}
    </ul>
  )
}
