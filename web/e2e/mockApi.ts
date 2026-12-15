import type { Page } from '@playwright/test'
import league from '../src/test/fixtures/league.json' with { type: 'json' }
import projectionJson from '../src/test/fixtures/projection.json' with { type: 'json' }
import tradesJson from '../src/test/fixtures/trades.json' with { type: 'json' }
import userLeagues from '../src/test/fixtures/user-leagues.json' with { type: 'json' }
import type { ProjectionResponse } from '../src/api/types.ts'

// Responses recorded from the real API on the fixture league (see src/test/fixtures/README.md), served
// by intercepting /api requests so the smoke test needs no backend.

type Projection = ProjectionResponse
const projection = projectionJson as unknown as Projection

export interface MockOptions {
  /** Extra leagues for the picker, so screenshots show more than the one recorded league. */
  extraLeagues?: boolean
  /** Simulate FantasyCalc being down and a TE-premium league, to show the stale and approximate notices. */
  degraded?: boolean
  /** Delay before each response, to capture skeleton loaders. */
  delayMs?: number
  /** Turn the trade assistant on, answering every question with a canned, streamed answer. */
  assistant?: boolean
}

/** A canned assistant answer, in the server-sent event format the analytics service streams. */
export const ASSISTANT_ANSWER = [
  { type: 'tool_call', id: 't1', name: 'find_players', input: { query: 'Rhamondre Stevenson' } },
  { type: 'tool_call', id: 't2', name: 'trade_ideas', input: { player: 'Stevenson' } },
  { type: 'tool_result', id: 't1', name: 'find_players', ok: true, summary: '1 match' },
  { type: 'tool_result', id: 't2', name: 'trade_ideas', ok: true, summary: '13 of 32 trades' },
  {
    type: 'text',
    text:
      "**Team 10** is the best fit. They're contending and thin at RB2, and Stevenson (28) helps them win now " +
      "while you're retooling.\n\n" +
      '- **Team 10:** Stevenson + Woody Marks for their 2028 1st and 2027 2nd (Late). Your window-weighted strength ' +
      'rises 1.2%, theirs 0.8%, and the values are within 3%.\n' +
      "- **Team 7:** Stevenson for Michael Mayer and Wan'Dale Robinson. A smaller gain for you (0.5%), but they gain " +
      '2.7%, so they are likely to say yes.\n\n' +
      'Values can lag the news, so check his status before you send an offer.',
  },
  { type: 'done', model: 'claude-opus-5-5', costUsd: 0.0284, usage: {}, toolCalls: [] },
]

export async function mockApi(page: Page, options: MockOptions = {}) {
  const leagues = options.extraLeagues
    ? {
        ...userLeagues,
        freshness: { asOf: new Date().toISOString(), ageSeconds: 0, stale: false },
        leagues: [
          ...userLeagues.leagues,
          { leagueId: '2001', name: 'Superflex Startup League', season: 2026, status: 'IN_SEASON', dynasty: true, totalRosters: 10, superflex: true },
          { leagueId: '2002', name: 'Office Redraft', season: 2026, status: 'IN_SEASON', dynasty: false, totalRosters: 12, superflex: false },
        ],
      }
    : { ...userLeagues, freshness: { asOf: new Date().toISOString(), ageSeconds: 0, stale: false } }
  const now = new Date().toISOString()
  const fresh = (p: Projection): Projection => {
    const stamp = { asOf: now, ageSeconds: 0, stale: false }
    return { ...p, freshness: stamp, sources: { league: stamp, players: stamp, values: stamp } }
  }
  const degraded = (p: Projection): Projection => {
    const old = { asOf: new Date(Date.now() - 26 * 3600_000).toISOString(), ageSeconds: 26 * 3600, stale: true }
    const stamp = { asOf: now, ageSeconds: 0, stale: false }
    return {
      ...p,
      valueFormat: { ...p.valueFormat, approximations: ["TE premium (+0.5 per reception) isn't modeled; values are for standard TE scoring"] },
      freshness: old,
      sources: { league: stamp, players: stamp, values: old },
    }
  }

  await page.route('**/assistant/**', async (route) => {
    const url = new URL(route.request().url())
    if (url.pathname === '/assistant/status') {
      const status = options.assistant
        ? { enabled: true, model: 'claude-opus-5-5', rateLimit: { requests: 10, windowSeconds: 600 } }
        : { enabled: false, model: null, rateLimit: { requests: 0, windowSeconds: 0 } }
      return route.fulfill({ contentType: 'application/json', body: JSON.stringify(status) })
    }
    return route.fulfill({
      contentType: 'text/event-stream',
      body: ASSISTANT_ANSWER.map((e) => `data: ${JSON.stringify(e)}\n\n`).join(''),
    })
  })

  await page.route('**/api/**', async (route) => {
    const url = new URL(route.request().url())
    if (options.delayMs) await new Promise((r) => setTimeout(r, options.delayMs))
    const json = (body: unknown, status = 200) =>
      route.fulfill({ status, contentType: status === 200 ? 'application/json' : 'application/problem+json', body: JSON.stringify(body) })

    if (/^\/api\/users\/manager1\/leagues$/.test(url.pathname)) return json(leagues)
    if (/^\/api\/users\/[^/]+\/leagues$/.test(url.pathname)) {
      return json({ title: 'Not found', status: 404, detail: 'No Sleeper user named that' }, 404)
    }
    const projectionMatch = url.pathname.match(/^\/api\/leagues\/([^/]+)\/projection$/)
    if (projectionMatch) {
      return json(options.degraded ? degraded(projection) : fresh({ ...projection, leagueId: projectionMatch[1] }))
    }
    if (/^\/api\/leagues\/[^/]+\/trades$/.test(url.pathname)) {
      const stamp = { asOf: now, ageSeconds: 0, stale: false }
      return json({ ...tradesJson, freshness: stamp, sources: { league: stamp, players: stamp, values: stamp } })
    }
    if (/^\/api\/leagues\/[^/]+$/.test(url.pathname)) return json(league)
    return json({ title: 'Not found', status: 404 }, 404)
  })
}
