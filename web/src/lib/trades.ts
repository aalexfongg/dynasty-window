import type { Position, TeamOutlook, TradeAsset, TradeSuggestion, TradesResponse, WindowTier } from '../api/types'

export interface TradeFilters {
  /** A partner's roster ID, or null for everyone. */
  partner: number | null
  /** Only trades moving a player at this position, or null for any. */
  position: Position | null
  /** Only partners in this window tier, or null for any. */
  window: WindowTier | null
}

export const NO_FILTERS: TradeFilters = { partner: null, position: null, window: null }

export const TRADE_POSITIONS: Position[] = ['QB', 'RB', 'WR', 'TE']

export function filterSuggestions(suggestions: TradeSuggestion[], f: TradeFilters): TradeSuggestion[] {
  return suggestions.filter(
    (s) =>
      (f.partner === null || s.partnerRosterId === f.partner) &&
      (f.position === null || s.positions.includes(f.position)) &&
      (f.window === null || s.partnerTier === f.window),
  )
}

export function yourTeam(trades: TradesResponse): TeamOutlook | undefined {
  return trades.teams.find((t) => t.rosterId === trades.rosterId)
}

/** League-mates, best positional fit with you first; ties by team name. */
export function partners(trades: TradesResponse): TeamOutlook[] {
  return trades.teams
    .filter((t) => t.rosterId !== trades.rosterId)
    .sort((a, b) => b.fitWithYou - a.fitWithYou || a.teamName.localeCompare(b.teamName, undefined, { numeric: true }))
}

/** How many suggestions each partner has, for the partner filter's counts. */
export function countByPartner(suggestions: TradeSuggestion[]): Map<number, number> {
  const counts = new Map<number, number>()
  for (const s of suggestions) counts.set(s.partnerRosterId, (counts.get(s.partnerRosterId) ?? 0) + 1)
  return counts
}

/** "+1.2%" or "−0.4%" with a real minus sign. */
export function formatPct(pct: number): string {
  const rounded = Math.round(pct * 10) / 10
  if (rounded === 0) return '0%'
  return `${rounded > 0 ? '+' : '−'}${Math.abs(rounded).toFixed(1)}%`
}

/** "RB · 24 · NE" for a player, "Pick" for a pick. */
export function assetMeta(asset: TradeAsset): string {
  if (asset.kind === 'PICK') return 'Draft pick'
  const parts: string[] = [asset.position ?? '']
  if (asset.age !== null) parts.push(String(Math.floor(asset.age)))
  if (asset.nflTeam) parts.push(asset.nflTeam)
  return parts.filter(Boolean).join(' · ')
}

/** Fairness as a whole percentage: 0.974 -> 97. */
export function fairnessPercent(ratio: number): number {
  return Math.round(ratio * 100)
}

export function sideValue(side: TradeAsset[]): number {
  return side.reduce((sum, a) => sum + a.marketValue, 0)
}
