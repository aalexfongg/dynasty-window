import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { FIXTURE_LEAGUE_ID, FIXTURE_USER_ID, fixtureProjection, json, renderRoute, stubApi } from '../test/render'

const PATH = `/leagues/${FIXTURE_LEAGUE_ID}?user=${FIXTURE_USER_ID}`
const ENABLED = { enabled: true, model: 'claude-opus-5-5', rateLimit: { requests: 10, windowSeconds: 600 } }

function sse(events: unknown[]): Response {
  const body = events.map((e) => `data: ${JSON.stringify(e)}\n\n`).join('')
  // Split mid-event to exercise the parser's buffering.
  const cut = Math.floor(body.length / 2)
  const stream = new ReadableStream<Uint8Array>({
    start(controller) {
      const enc = new TextEncoder()
      controller.enqueue(enc.encode(body.slice(0, cut)))
      controller.enqueue(enc.encode(body.slice(cut)))
      controller.close()
    },
  })
  return new Response(stream, { headers: { 'Content-Type': 'text/event-stream' } })
}

// stubApi's mock is typed for fetch(input) only; the chat request also passes init.
const bodyOf = (call: unknown[]) => JSON.parse(String((call[1] as RequestInit).body))

const ANSWER = [
  { type: 'tool_call', id: 't1', name: 'trade_ideas', input: { player: 'Stevenson' } },
  { type: 'tool_result', id: 't1', name: 'trade_ideas', ok: true, summary: '13 of 32 trades' },
  { type: 'text', text: 'Send **Rhamondre Stevenson** ' },
  { type: 'text', text: 'to Team 10.' },
  { type: 'done', model: 'claude-opus-5-5', costUsd: 0.0312, usage: {} },
]

describe('AssistantLauncher', () => {
  it('stays hidden when the assistant is not set up', async () => {
    stubApi({
      '/api/leagues/[^/]+/projection': () => json(fixtureProjection),
      '/assistant/status': () => json({ enabled: false, model: null, rateLimit: { requests: 0, windowSeconds: 0 } }),
    })
    renderRoute(PATH)
    await screen.findByRole('heading', { name: fixtureProjection.leagueName })
    await screen.findAllByText('Team 1')
    expect(screen.queryByRole('button', { name: /ask the assistant/i })).not.toBeInTheDocument()
  })

  it('streams an answer with the lookups it made and its cost', async () => {
    const fetchMock = stubApi({
      '/api/leagues/[^/]+/projection': () => json(fixtureProjection),
      '/assistant/status': () => json(ENABLED),
      '/assistant/chat': () => sse(ANSWER),
    })
    renderRoute(PATH)
    await userEvent.click(await screen.findByRole('button', { name: /ask the assistant/i }))
    const dialog = screen.getByRole('dialog', { name: 'Trade assistant' })
    await userEvent.type(within(dialog).getByLabelText('Ask the assistant'), 'Who should I trade Rhamondre Stevenson to?')
    await userEvent.click(within(dialog).getByRole('button', { name: 'Ask' }))

    const log = within(dialog).getByRole('list', { name: 'Conversation' })
    await within(log).findByText('Rhamondre Stevenson')
    expect(log).toHaveTextContent('Send Rhamondre Stevenson to Team 10.')
    expect(within(log).getByText('Searched trade ideas')).toHaveClass('is-done')
    expect(within(log).getByText('Cost of this answer: $0.031')).toBeInTheDocument()

    const chatCall = fetchMock.mock.calls.find(([u]) => String(u) === '/assistant/chat')!
    const body = bodyOf(chatCall)
    expect(body).toEqual({
      leagueId: FIXTURE_LEAGUE_ID,
      rosterId: fixtureProjection.teams.find((t) => t.ownerId === FIXTURE_USER_ID)!.rosterId,
      messages: [{ role: 'user', content: 'Who should I trade Rhamondre Stevenson to?' }],
    })
  })

  it('sends the earlier conversation with a follow-up', async () => {
    const fetchMock = stubApi({
      '/api/leagues/[^/]+/projection': () => json(fixtureProjection),
      '/assistant/status': () => json(ENABLED),
      '/assistant/chat': () => sse([{ type: 'text', text: 'You are retooling.' }, { type: 'done', costUsd: 0.01 }]),
    })
    renderRoute(PATH)
    await userEvent.click(await screen.findByRole('button', { name: /ask the assistant/i }))
    await userEvent.click(screen.getByRole('button', { name: 'Am I a contender, or should I rebuild?' }))
    await screen.findByText('You are retooling.')
    await userEvent.type(screen.getByLabelText('Ask the assistant'), 'Why?{Enter}')
    await waitFor(() => expect(fetchMock.mock.calls.filter(([u]) => String(u) === '/assistant/chat')).toHaveLength(2))
    const second = fetchMock.mock.calls.filter(([u]) => String(u) === '/assistant/chat')[1]
    expect(bodyOf(second).messages).toEqual([
      { role: 'user', content: 'Am I a contender, or should I rebuild?' },
      { role: 'assistant', content: 'You are retooling.' },
      { role: 'user', content: 'Why?' },
    ])
  })

  it('shows the server message when rate limited, and errors from the stream', async () => {
    let calls = 0
    stubApi({
      '/api/leagues/[^/]+/projection': () => json(fixtureProjection),
      '/assistant/status': () => json(ENABLED),
      '/assistant/chat': () =>
        ++calls === 1
          ? json({ detail: "You've asked a lot of questions. Try again in 3 min." }, 429)
          : sse([{ type: 'error', message: 'The assistant is busy right now.' }]),
    })
    renderRoute(PATH)
    await userEvent.click(await screen.findByRole('button', { name: /ask the assistant/i }))
    await userEvent.type(screen.getByLabelText('Ask the assistant'), 'Hi{Enter}')
    expect(await screen.findByText("You've asked a lot of questions. Try again in 3 min.")).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText('Ask the assistant'), 'Hi again{Enter}')
    expect(await screen.findByText('The assistant is busy right now.')).toBeInTheDocument()
  })
})
