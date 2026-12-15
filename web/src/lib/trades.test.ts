import { describe, expect, it } from 'vitest'
import type { TradeSuggestion, TradesResponse } from '../api/types'
import tradesJson from '../test/fixtures/trades.json'
import { NO_FILTERS, assetMeta, countByPartner, filterSuggestions, formatPct, partners, yourTeam } from './trades'

const trades = tradesJson as unknown as TradesResponse

describe('filterSuggestions', () => {
  it('returns everything with no filters', () => {
    expect(filterSuggestions(trades.suggestions, NO_FILTERS)).toHaveLength(trades.suggestions.length)
  })

  it('filters by partner, position and window together', () => {
    const first = trades.suggestions[0]
    const byPartner = filterSuggestions(trades.suggestions, { ...NO_FILTERS, partner: first.partnerRosterId })
    expect(byPartner.length).toBeGreaterThan(0)
    expect(byPartner.every((s) => s.partnerRosterId === first.partnerRosterId)).toBe(true)

    const rb = filterSuggestions(trades.suggestions, { ...NO_FILTERS, position: 'RB' })
    expect(rb.every((s) => s.positions.includes('RB'))).toBe(true)

    const rebuilders = filterSuggestions(trades.suggestions, { ...NO_FILTERS, window: 'REBUILD' })
    expect(rebuilders.every((s) => s.partnerTier === 'REBUILD')).toBe(true)

    const both = filterSuggestions(trades.suggestions, { partner: first.partnerRosterId, position: 'K', window: null })
    expect(both).toEqual([])
  })
})

describe('partners', () => {
  it('excludes you and sorts by positional fit', () => {
    const list = partners(trades)
    expect(list).toHaveLength(trades.teams.length - 1)
    expect(list.some((t) => t.rosterId === trades.rosterId)).toBe(false)
    for (let i = 1; i < list.length; i++) expect(list[i - 1].fitWithYou).toBeGreaterThanOrEqual(list[i].fitWithYou)
    expect(yourTeam(trades)?.rosterId).toBe(trades.rosterId)
  })
})

describe('formatting', () => {
  it('formats signed percentages', () => {
    expect(formatPct(1.234)).toBe('+1.2%')
    expect(formatPct(-0.44)).toBe('−0.4%')
    expect(formatPct(0.01)).toBe('0%')
  })

  it('describes players and picks', () => {
    expect(assetMeta({ kind: 'PLAYER', id: '1', name: 'X', position: 'RB', nflTeam: 'NE', age: 28.8, marketValue: 1 })).toBe('RB · 28 · NE')
    expect(assetMeta({ kind: 'PICK', id: 'p', name: '2028 1st', position: null, nflTeam: null, age: null, marketValue: 1 })).toBe('Draft pick')
  })

  it('counts suggestions per partner', () => {
    const s = (partnerRosterId: number) => ({ partnerRosterId }) as TradeSuggestion
    expect(countByPartner([s(1), s(2), s(1)]).get(1)).toBe(2)
  })
})
