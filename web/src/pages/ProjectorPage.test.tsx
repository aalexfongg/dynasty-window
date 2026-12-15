import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { ProjectionResponse } from '../api/types'
import { saveLastVisit } from '../lib/storage'
import { FIXTURE_LEAGUE_ID, FIXTURE_USER_ID, fixtureProjection, json, renderRoute, stubApi } from '../test/render'

const PATH = `/leagues/${FIXTURE_LEAGUE_ID}?user=${FIXTURE_USER_ID}`

function serve(projection: ProjectionResponse = fixtureProjection) {
  return stubApi({ '/api/leagues/[^/]+/projection': () => json(projection) })
}

async function renderProjector(path = PATH) {
  const result = renderRoute(path)
  await screen.findByRole('heading', { level: 1, name: 'Fixture Dynasty League' })
  await screen.findByRole('region', { name: 'Projected standings' })
  return result
}

describe('ProjectorPage', () => {
  it("shows the user's team in a hero card with its label, rank and reasons", async () => {
    serve()
    await renderProjector()

    const hero = screen.getByRole('region', { name: 'Team 1' })
    expect(within(hero).getByText('Your team')).toBeInTheDocument()
    expect(within(hero).getByText('Retool')).toBeInTheDocument()
    expect(within(hero).getAllByText('9th').length).toBeGreaterThan(0)
    expect(within(hero).getByText('of 12 in 2026')).toBeInTheDocument()
    for (const reason of fixtureProjection.teams.find((t) => t.ownerId === FIXTURE_USER_ID)!.window.reasons) {
      expect(within(hero).getByText(reason)).toBeInTheDocument()
    }
  })

  it("pins the user's team first in the standings, then league-mates by this season's strength", async () => {
    serve()
    await renderProjector()

    const table = screen.getByRole('table')
    const rows = within(table).getAllByRole('row').slice(1)
    expect(rows).toHaveLength(12)
    expect(rows[0]).toHaveTextContent('Team 1')
    expect(rows[0]).toHaveTextContent('You')
    expect(rows[1]).toHaveTextContent('Team 14')
    expect(rows[1]).toHaveTextContent('Contender')
    // Rank deltas: Team 11 drops from 5th to 9th in 2027.
    const team11 = rows.find((r) => r.textContent?.includes('Team 11'))!
    expect(within(team11).getByText('Fringe (trending down)')).toBeInTheDocument()
    expect(team11).toHaveTextContent('9th▼4 spots down')
  })

  it('sorts the table by a column header', async () => {
    serve()
    await renderProjector()
    const table = screen.getByRole('table')

    await userEvent.click(within(table).getByRole('button', { name: 'Team' }))
    const header = within(table).getByRole('columnheader', { name: 'Team' })
    expect(header).toHaveAttribute('aria-sort', 'ascending')
    const names = within(table)
      .getAllByRole('row')
      .slice(2) // header, then the pinned user row
      .map((r) => r.querySelector('.team-name')!.textContent)
    expect(names.slice(0, 4)).toEqual(['Team 2', 'Team 3', 'Team 4', 'Team 5'])
  })

  it('opens a team sheet with the lineup, bench and picks for each season', async () => {
    serve()
    await renderProjector()

    await userEvent.click(within(screen.getByRole('table')).getByRole('button', { name: /Team 14/ }))
    const sheet = screen.getByRole('dialog', { name: /Team 14/ })
    expect(within(sheet).getByRole('heading', { name: /Optimal lineup/ })).toBeInTheDocument()
    expect(within(sheet).getByText('Josh Allen')).toBeInTheDocument()
    expect(within(sheet).getByText(/none count yet/)).toBeInTheDocument()

    await userEvent.click(within(sheet).getByRole('button', { name: '2027' }))
    expect(within(sheet).getByText('2027 1st (Late)')).toBeInTheDocument()

    await userEvent.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  })

  it('toggles the chart between strength and rank', async () => {
    serve()
    await renderProjector()
    const strength = screen.getByRole('button', { name: 'Strength' })
    const rank = screen.getByRole('button', { name: 'Rank' })
    expect(strength).toHaveAttribute('aria-pressed', 'true')

    await userEvent.click(rank)
    expect(rank).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByText('Projected league rank by season. Up is better.')).toBeInTheDocument()
  })

  it('lets keyboard users highlight a team on the chart', async () => {
    serve()
    await renderProjector()
    const list = screen.getByRole('list', { name: 'Highlight a team on the chart' })
    const chip = within(list).getByRole('button', { name: 'Team 8' })

    await userEvent.click(chip)
    expect(chip).toHaveAttribute('aria-pressed', 'true')
    expect(within(list).getByRole('button', { name: 'Team 1 (you)' })).toBeInTheDocument()
  })

  it('warns when values are stale and when the format is approximate', async () => {
    const old = { asOf: '2026-12-13T10:00:00Z', ageSeconds: 26 * 3600, stale: true }
    const ok = { asOf: '2026-12-14T12:00:00Z', ageSeconds: 0, stale: false }
    serve({
      ...fixtureProjection,
      valueFormat: { ...fixtureProjection.valueFormat, approximations: ["TE premium (+0.5 per reception) isn't modeled"] },
      freshness: old,
      sources: { league: ok, players: ok, values: old },
    })
    await renderProjector()

    expect(screen.getByRole('status')).toHaveTextContent(/Showing values from \d+ (hours|days) ago; FantasyCalc is unavailable/)
    expect(screen.getByRole('note')).toHaveTextContent("TE premium (+0.5 per reception) isn't modeled")
    expect(screen.getByText(/saved copy/)).toBeInTheDocument()
  })

  it('shows no notices when everything is fresh and exact', async () => {
    serve()
    await renderProjector()
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
    expect(screen.queryByText(/approximate/)).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'FantasyCalc' })).toBeInTheDocument()
  })

  it('falls back to the last user on this device when the link has no user', async () => {
    saveLastVisit({ userId: FIXTURE_USER_ID })
    serve()
    await renderProjector(`/leagues/${FIXTURE_LEAGUE_ID}`)
    expect(screen.getByRole('region', { name: 'Team 1' })).toBeInTheDocument()
  })

  it('asks which team is yours when the user is unknown', async () => {
    serve()
    await renderProjector(`/leagues/${FIXTURE_LEAGUE_ID}`)
    expect(screen.getByText('Which team is yours?')).toBeInTheDocument()
    expect(screen.queryByText('You')).not.toBeInTheDocument()
  })

  it('shows skeletons while loading', async () => {
    stubApi({ '/api/leagues/[^/]+/projection': () => new Promise<Response>(() => {}) })
    renderRoute(PATH)
    expect(await screen.findByLabelText('Loading projection')).toHaveAttribute('aria-busy', 'true')
  })

  it('explains an unknown league', async () => {
    stubApi({ '/api/leagues/[^/]+/projection': () => json({ title: 'Not found', detail: 'No Sleeper league with ID 42' }, 404) })
    renderRoute('/leagues/42')
    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('League not found')
    expect(alert).toHaveTextContent('No Sleeper league with ID 42')
  })
})
