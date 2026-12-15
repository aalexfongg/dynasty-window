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
}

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
