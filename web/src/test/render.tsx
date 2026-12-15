import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render } from '@testing-library/react'
import { RouterProvider, createMemoryRouter } from 'react-router'
import { vi } from 'vitest'
import type { ProjectionResponse, TradesResponse, UserLeaguesResponse } from '../api/types'
import { createRoutes } from '../routes'
import projectionJson from './fixtures/projection.json'
import tradesJson from './fixtures/trades.json'
import userLeaguesJson from './fixtures/user-leagues.json'

/** The recorded fixture league: 12 teams, 1QB, 2026 in season. manager1 owns "Team 1" (9th, Retool). */
export const fixtureProjection = projectionJson as unknown as ProjectionResponse
export const fixtureUserLeagues = userLeaguesJson as unknown as UserLeaguesResponse
/** Trade ideas for Team 1 in the fixture league, from the real trade engine. */
export const fixtureTrades = tradesJson as unknown as TradesResponse
export const FIXTURE_USER_ID = fixtureUserLeagues.user.userId
export const FIXTURE_LEAGUE_ID = fixtureProjection.leagueId

/** Renders the real route table at `path` with a fresh, non-retrying query cache. */
export function renderRoute(path: string) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const router = createMemoryRouter(createRoutes(client), { initialEntries: [path] })
  const result = render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  )
  return { ...result, router }
}

type Handler = (url: URL) => Response | Promise<Response>

/** Stubs fetch with a handler per path pattern; anything unmatched is a 404 problem. */
export function stubApi(handlers: Record<string, Handler>) {
  const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
    const url = new URL(String(input), 'http://localhost')
    for (const [pattern, handler] of Object.entries(handlers)) {
      if (new RegExp(`^${pattern}$`).test(url.pathname)) return handler(url)
    }
    return json({ title: 'Not found', status: 404 }, 404)
  })
  vi.stubGlobal('fetch', fetchMock)
  return fetchMock
}

export function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': status < 400 ? 'application/json' : 'application/problem+json' },
  })
}
