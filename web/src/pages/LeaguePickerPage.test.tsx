import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { loadLastVisit, saveLastVisit } from '../lib/storage'
import { validateUsername } from '../lib/validation'
import { FIXTURE_LEAGUE_ID, FIXTURE_USER_ID, fixtureUserLeagues, json, renderRoute, stubApi } from '../test/render'

const withRedraft = {
  ...fixtureUserLeagues,
  leagues: [
    ...fixtureUserLeagues.leagues,
    { leagueId: '77', name: 'Office Redraft', season: 2026, status: 'IN_SEASON', dynasty: false, totalRosters: 10, superflex: true },
  ],
}

describe('LeaguePickerPage', () => {
  it("lists the user's leagues with format badges, dynasty first", async () => {
    const fetchMock = stubApi({ '/api/users/manager1/leagues': () => json(withRedraft) })
    renderRoute('/')

    await userEvent.type(screen.getByLabelText('Sleeper username'), 'manager1')
    await userEvent.click(screen.getByRole('button', { name: 'Find leagues' }))

    const links = await screen.findAllByRole('link', { name: /League|Redraft/ })
    expect(links.map((l) => l.textContent)).toEqual([
      expect.stringContaining('Fixture Dynasty League'),
      expect.stringContaining('Office Redraft'),
    ])
    const dynasty = links[0]
    expect(within(dynasty).getByText('Dynasty')).toBeInTheDocument()
    expect(within(dynasty).getByText('1QB')).toBeInTheDocument()
    expect(within(dynasty).getByText('12 teams')).toBeInTheDocument()
    expect(within(links[1]).getByText('Superflex')).toBeInTheDocument()
    expect(dynasty).toHaveAttribute('href', `/leagues/${FIXTURE_LEAGUE_ID}?user=${FIXTURE_USER_ID}`)
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('validates the username before calling the API', async () => {
    const fetchMock = stubApi({})
    renderRoute('/')

    await userEvent.click(screen.getByRole('button', { name: 'Find leagues' }))
    expect(screen.getByRole('alert')).toHaveTextContent('Enter your Sleeper username.')
    expect(screen.getByLabelText('Sleeper username')).toHaveAttribute('aria-invalid', 'true')

    await userEvent.type(screen.getByLabelText('Sleeper username'), 'two words')
    await userEvent.click(screen.getByRole('button', { name: 'Find leagues' }))
    expect(screen.getByRole('alert')).toHaveTextContent("don't contain spaces")
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('explains an unknown username inline', async () => {
    stubApi({ '/api/users/ghost/leagues': () => json({ title: 'Not found', detail: 'No Sleeper user ghost' }, 404) })
    renderRoute('/')

    await userEvent.type(screen.getByLabelText('Sleeper username'), 'ghost')
    await userEvent.click(screen.getByRole('button', { name: 'Find leagues' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('No Sleeper user named “ghost”')
  })

  it('shows the API problem and a retry button when Sleeper is down', async () => {
    stubApi({
      '/api/users/manager1/leagues': () =>
        json({ title: 'Data source unavailable', detail: "Sleeper is unavailable right now and there's no cached copy yet." }, 503),
    })
    renderRoute('/')

    await userEvent.type(screen.getByLabelText('Sleeper username'), 'manager1')
    await userEvent.click(screen.getByRole('button', { name: 'Find leagues' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent("Couldn't load leagues")
    expect(alert).toHaveTextContent('Sleeper is unavailable right now')
    expect(within(alert).getByRole('button', { name: 'Retry' })).toBeInTheDocument()
  })

  it('remembers the last username and loads its leagues on return', async () => {
    saveLastVisit({ username: 'manager1', leagueId: FIXTURE_LEAGUE_ID })
    stubApi({ '/api/users/manager1/leagues': () => json(fixtureUserLeagues) })
    renderRoute('/')

    expect(screen.getByLabelText('Sleeper username')).toHaveValue('manager1')
    const card = await screen.findByRole('link', { name: /Fixture Dynasty League/ })
    expect(within(card).getByText('Last opened')).toBeInTheDocument()
  })

  it('saves the chosen league when a card is opened', async () => {
    stubApi({
      '/api/users/manager1/leagues': () => json(fixtureUserLeagues),
      '/api/leagues/.+/projection': () => new Promise<Response>(() => {}),
    })
    renderRoute('/')
    await userEvent.type(screen.getByLabelText('Sleeper username'), 'manager1')
    await userEvent.click(screen.getByRole('button', { name: 'Find leagues' }))
    await userEvent.click(await screen.findByRole('link', { name: /Fixture Dynasty League/ }))

    expect(loadLastVisit()).toMatchObject({ username: 'manager1', userId: FIXTURE_USER_ID, leagueId: FIXTURE_LEAGUE_ID })
  })

  it('credits FantasyCalc', () => {
    stubApi({})
    renderRoute('/')
    expect(screen.getByRole('link', { name: 'FantasyCalc' })).toHaveAttribute('href', 'https://www.fantasycalc.com')
  })
})

describe('validateUsername', () => {
  it('accepts plausible usernames', () => {
    expect(validateUsername('manager1')).toBeNull()
    expect(validateUsername('  Dynasty_King  ')).toBeNull()
  })

  it('rejects empty, spaced, overlong and path-like input', () => {
    expect(validateUsername('')).toMatch(/Enter/)
    expect(validateUsername('a b')).toMatch(/spaces/)
    expect(validateUsername('x'.repeat(41))).toMatch(/longer/)
    expect(validateUsername('../admin')).toMatch(/letters/)
  })
})

describe('LeaguePickerPage storage', () => {
  it('remembers a username as soon as Sleeper confirms it', async () => {
    stubApi({ '/api/users/manager1/leagues': () => json(fixtureUserLeagues) })
    renderRoute('/')
    await userEvent.type(screen.getByLabelText('Sleeper username'), 'manager1')
    await userEvent.click(screen.getByRole('button', { name: 'Find leagues' }))
    await screen.findByRole('link', { name: /Fixture Dynasty League/ })
    expect(loadLastVisit()).toMatchObject({ username: 'manager1', userId: FIXTURE_USER_ID })
  })
})
