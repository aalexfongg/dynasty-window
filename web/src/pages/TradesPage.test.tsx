import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { FIXTURE_LEAGUE_ID, FIXTURE_USER_ID, fixtureProjection, fixtureTrades, json, renderRoute, stubApi } from '../test/render'

const PATH = `/leagues/${FIXTURE_LEAGUE_ID}/trades?user=${FIXTURE_USER_ID}`

function serve(trades: unknown = fixtureTrades, status = 200) {
  return stubApi({
    '/api/leagues/[^/]+/projection': () => json(fixtureProjection),
    '/api/leagues/[^/]+/trades': () => json(trades, status),
  })
}

async function renderTrades(path = PATH) {
  const result = renderRoute(path)
  await screen.findByRole('heading', { level: 2, name: 'Trade ideas' })
  return result
}

const cards = () => screen.getAllByRole('article')

describe('TradesPage', () => {
  it('asks for trades for your roster and shows every suggestion', async () => {
    const fetchMock = serve()
    await renderTrades()

    const tradesCall = fetchMock.mock.calls.map(([u]) => String(u)).find((u) => u.includes('/trades'))
    expect(tradesCall).toContain(`rosterId=${fixtureTrades.rosterId}`)
    expect(cards()).toHaveLength(fixtureTrades.suggestions.length)
    expect(screen.getByText(`${fixtureTrades.suggestions.length} of ${fixtureTrades.suggestions.length}`)).toBeInTheDocument()
  })

  it('shows your depth by position and the reasons for each trade', async () => {
    serve()
    await renderTrades()

    const you = screen.getByRole('region', { name: 'Team 1' })
    const depth = within(you).getByRole('list', { name: 'Your depth by position' })
    expect(within(depth).getAllByRole('listitem').map((li) => li.textContent?.slice(0, 2))).toEqual(['QB', 'RB', 'WR', 'TE'])

    const first = fixtureTrades.suggestions[0]
    const card = cards()[0]
    expect(within(card).getByRole('heading', { name: first.partnerTeamName })).toBeInTheDocument()
    expect(within(card).getByText(first.reasons[0])).toBeInTheDocument()
    for (const asset of [...first.give, ...first.get]) expect(within(card).getByText(asset.name)).toBeInTheDocument()
    expect(within(card).getByText('Your window').nextSibling).toHaveTextContent(/^\+/)
    expect(within(card).getByText('Their window').nextSibling).toHaveTextContent(/^\+/)
  })

  it('filters by position, window and partner', async () => {
    serve()
    await renderTrades()

    await userEvent.click(within(screen.getByRole('group', { name: 'Position' })).getByRole('button', { name: 'QB' }))
    const qb = fixtureTrades.suggestions.filter((s) => s.positions.includes('QB'))
    expect(screen.queryAllByRole('article')).toHaveLength(qb.length)

    await userEvent.click(within(screen.getByRole('group', { name: 'Position' })).getByRole('button', { name: 'All' }))
    await userEvent.click(within(screen.getByRole('group', { name: 'Their window' })).getByRole('button', { name: 'Rebuild' }))
    const rebuild = fixtureTrades.suggestions.filter((s) => s.partnerTier === 'REBUILD')
    expect(screen.queryAllByRole('article')).toHaveLength(rebuild.length)

    await userEvent.click(within(screen.getByRole('group', { name: 'Their window' })).getByRole('button', { name: 'All' }))
    const partner = fixtureTrades.suggestions[0]
    await userEvent.selectOptions(screen.getByRole('combobox'), String(partner.partnerRosterId))
    expect(cards().every((c) => within(c).queryByRole('heading', { name: partner.partnerTeamName }))).toBe(true)
  })

  it('asks which team is yours when it cannot tell', async () => {
    serve()
    renderRoute(`/leagues/${FIXTURE_LEAGUE_ID}/trades?user=someone-else`)

    const picker = await screen.findByRole('combobox', { name: /Pick your team/ })
    await userEvent.selectOptions(picker, String(fixtureTrades.rosterId))
    expect(await screen.findByRole('heading', { level: 2, name: 'Trade ideas' })).toBeInTheDocument()
  })

  it('shows an error with a retry when trade ideas fail to load', async () => {
    serve({ title: 'Service unavailable', status: 503, detail: 'Sleeper is unavailable and nothing is cached.' }, 503)
    renderRoute(PATH)

    expect(await screen.findByRole('alert')).toHaveTextContent('Sleeper is unavailable and nothing is cached.')
    expect(screen.getByRole('button', { name: 'Retry' })).toBeInTheDocument()
  })

  it('links back to the projector with your team kept', async () => {
    serve()
    await renderTrades()

    const tab = screen.getByRole('link', { name: 'Window projector' })
    expect(tab).toHaveAttribute('href', `/leagues/${FIXTURE_LEAGUE_ID}?user=${FIXTURE_USER_ID}`)
    expect(screen.getByRole('link', { name: 'Trade ideas' })).toHaveAttribute('aria-current', 'page')
  })
})
