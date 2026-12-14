import type { Freshness, ValueFormat, WindowTier } from '../api/types'

const compact = new Intl.NumberFormat('en-US', { notation: 'compact', maximumFractionDigits: 1 })
const full = new Intl.NumberFormat('en-US')

/** 45965 -> "46k". Strength sums are large and only their relative size matters at a glance. */
export function formatStrength(value: number): string {
  return compact.format(value).toLowerCase()
}

export function formatNumber(value: number): string {
  return full.format(value)
}

/** 1 -> "1st", 12 -> "12th", 22 -> "22nd". */
export function ordinal(n: number): string {
  const mod100 = n % 100
  if (mod100 >= 11 && mod100 <= 13) return `${n}th`
  switch (n % 10) {
    case 1:
      return `${n}st`
    case 2:
      return `${n}nd`
    case 3:
      return `${n}rd`
    default:
      return `${n}th`
  }
}

/** A plain-English age: "just now", "4 minutes ago", "26 hours ago", "3 days ago". */
export function formatAge(ageSeconds: number): string {
  if (ageSeconds < 60) return 'just now'
  const minutes = Math.floor(ageSeconds / 60)
  if (minutes < 60) return `${minutes} minute${minutes === 1 ? '' : 's'} ago`
  const hours = Math.floor(minutes / 60)
  if (hours < 48) return `${hours} hour${hours === 1 ? '' : 's'} ago`
  const days = Math.floor(hours / 24)
  return `${days} days ago`
}

/**
 * Age of a response now, not when the server computed it: `ageSeconds` was measured at `asOf + ageSeconds`,
 * and the page may have been open for a while since. Falls back to the server's figure when `asOf` won't parse.
 */
export function currentAgeSeconds(freshness: Freshness, now: number = Date.now()): number {
  const asOf = Date.parse(freshness.asOf)
  if (Number.isNaN(asOf)) return freshness.ageSeconds
  return Math.max(freshness.ageSeconds, Math.floor((now - asOf) / 1000))
}

export const TIER_NAMES: Record<WindowTier, string> = {
  CONTENDER: 'Contender',
  FRINGE: 'Fringe',
  RETOOL: 'Retool',
  REBUILD: 'Rebuild',
}

/** "1QB · 12 teams · Half PPR" */
export function describeFormat(format: ValueFormat): string {
  const qbs = format.numQbs >= 2 ? 'Superflex' : '1QB'
  const ppr = format.ppr === 1 ? 'PPR' : format.ppr === 0.5 ? 'Half PPR' : 'Standard'
  return `${qbs} · ${format.numTeams} teams · ${ppr}`
}

/** Up to two initials for an avatar tile: "Gridiron Gurus" -> "GG", "Team 14" -> "14" (numbers tell teams apart). */
export function initials(name: string): string {
  const words = name.trim().split(/\s+/).filter(Boolean)
  if (words.length === 0) return '?'
  const last = words[words.length - 1]
  if (words.length > 1 && /^\d{1,3}$/.test(last)) return last
  if (words.length === 1) return words[0].slice(0, 2).toUpperCase()
  return (words[0][0] + words[1][0]).toUpperCase()
}
