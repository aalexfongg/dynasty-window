import type { ReactNode } from 'react'
import type { WindowTier } from '../api/types'
import { TIER_NAMES, initials } from '../lib/format'

/** A shimmering placeholder shaped like the content it stands in for. Hidden from assistive tech. */
export function Skeleton({ width, height, radius, className = '' }: {
  width?: number | string
  height?: number | string
  radius?: number | string
  className?: string
}) {
  return (
    <span
      aria-hidden="true"
      className={`skeleton ${className}`}
      style={{ width, height, borderRadius: radius }}
    />
  )
}

/** The window label as a pill. Color is never the only signal: the tier name is always in the text. */
export function TierBadge({ tier, label, size = 'md' }: { tier: WindowTier; label?: string; size?: 'sm' | 'md' }) {
  return (
    <span className={`tier-badge tier-${tier.toLowerCase()} tier-badge-${size}`}>
      <span className="tier-dot" aria-hidden="true" />
      {label ?? TIER_NAMES[tier]}
    </span>
  )
}

export function TeamAvatar({ name, highlight = false, size = 36 }: { name: string; highlight?: boolean; size?: number }) {
  return (
    <span
      aria-hidden="true"
      className={`team-avatar${highlight ? ' team-avatar-you' : ''}`}
      style={{ width: size, height: size, fontSize: size * 0.36 }}
    >
      {initials(name)}
    </span>
  )
}

export function Pill({ children, tone = 'neutral' }: { children: ReactNode; tone?: 'neutral' | 'accent' | 'muted' }) {
  return <span className={`pill pill-${tone}`}>{children}</span>
}

type NoticeTone = 'info' | 'warning' | 'error'

/** An inline notice. Warnings and errors are announced to screen readers when they appear. */
export function Notice({ tone, title, children, action }: {
  tone: NoticeTone
  title?: string
  children?: ReactNode
  action?: ReactNode
}) {
  return (
    <div className={`notice notice-${tone}`} role={tone === 'info' ? 'note' : tone === 'error' ? 'alert' : 'status'}>
      <span className="notice-icon" aria-hidden="true">
        {tone === 'info' ? 'i' : '!'}
      </span>
      <div className="notice-body">
        {title && <strong className="notice-title">{title}</strong>}
        {children && <div>{children}</div>}
      </div>
      {action}
    </div>
  )
}

/** A small up or down arrow with the number of spots moved since the previous season. */
export function RankDelta({ delta }: { delta: number | null }) {
  if (delta === null || delta === 0) return null
  const up = delta > 0
  return (
    <span className={`rank-delta ${up ? 'up' : 'down'}`}>
      <span aria-hidden="true">{up ? '▲' : '▼'}</span>
      {Math.abs(delta)}
      <span className="visually-hidden">{up ? ' spots up' : ' spots down'}</span>
    </span>
  )
}
