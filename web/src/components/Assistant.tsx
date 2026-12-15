import { useQuery } from '@tanstack/react-query'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import { ApiError } from '../api/client'
import { assistantStatus, streamChat, type AssistantEvent, type ChatTurn } from '../api/assistant'
import { renderMarkdown } from '../lib/markdown'
import { BottomSheet } from './BottomSheet'

const TOOL_LABELS: Record<string, string> = {
  league_overview: 'Checked the league standings',
  team_details: 'Looked at a roster',
  find_players: 'Looked up players',
  trade_ideas: 'Searched trade ideas',
}

const SUGGESTIONS_WITH_TEAM = [
  'Am I a contender, or should I rebuild?',
  'What are my biggest needs?',
  'Which of my players should I sell, and to whom?',
  'Which teams are rebuilding?',
]
const SUGGESTIONS_WITHOUT_TEAM = ['Which teams are contending?', 'Which teams are rebuilding?']

interface ToolStep {
  id: string
  name: string
  done: boolean
  ok: boolean
  summary?: string
}

interface Message {
  role: 'user' | 'assistant'
  content: string
  steps?: ToolStep[]
  error?: string
  costUsd?: number | null
  pending?: boolean
}

/**
 * The "Ask the assistant" button and chat panel for one league. Renders nothing when the assistant isn't
 * set up on the server (no API key), so the rest of the app works the same without it.
 */
export function AssistantLauncher({ leagueId, rosterId }: { leagueId: string; rosterId: number | undefined }) {
  const status = useQuery({
    queryKey: ['assistantStatus'],
    queryFn: ({ signal }) => assistantStatus(signal),
    staleTime: Infinity,
    retry: false,
  })
  const [open, setOpen] = useState(false)
  // Kept here, not in the panel, so closing and reopening the panel keeps the conversation.
  const [messages, setMessages] = useState<Message[]>([])
  const [chatKey, setChatKey] = useState(`${leagueId}:${rosterId}`)
  if (chatKey !== `${leagueId}:${rosterId}`) {
    setChatKey(`${leagueId}:${rosterId}`)
    setMessages([])
  }

  if (!status.data?.enabled) return null
  return (
    <>
      {!open && (
        <button type="button" className="button button-primary assistant-fab" onClick={() => setOpen(true)}>
          <span aria-hidden="true">✦</span> Ask the assistant
        </button>
      )}
      <BottomSheet
        open={open}
        onClose={() => setOpen(false)}
        title="Trade assistant"
        initialSnap="full"
        className="sheet-chat"
      >
        <ChatPanel leagueId={leagueId} rosterId={rosterId} messages={messages} setMessages={setMessages} />
      </BottomSheet>
    </>
  )
}

function ChatPanel({ leagueId, rosterId, messages, setMessages }: {
  leagueId: string
  rosterId: number | undefined
  messages: Message[]
  setMessages: (update: (m: Message[]) => Message[]) => void
}) {
  const [draft, setDraft] = useState('')
  const abort = useRef<AbortController | null>(null)
  const end = useRef<HTMLDivElement>(null)
  const busy = messages.some((m) => m.pending)

  useEffect(() => () => abort.current?.abort(), [])
  useEffect(() => {
    end.current?.scrollIntoView?.({ block: 'end' })
  }, [messages])

  const updateLast = (fn: (m: Message) => Message) => setMessages((ms) => [...ms.slice(0, -1), fn(ms[ms.length - 1])])

  const ask = async (question: string) => {
    const text = question.trim()
    if (!text || busy) return
    setDraft('')
    const history: ChatTurn[] = [
      ...messages.filter((m) => !m.error && m.content).map((m) => ({ role: m.role, content: m.content })),
      { role: 'user', content: text },
    ]
    setMessages((ms) => [...ms, { role: 'user', content: text }, { role: 'assistant', content: '', steps: [], pending: true }])
    const controller = new AbortController()
    abort.current = controller
    const onEvent = (event: AssistantEvent) => updateLast((m) => apply(m, event))
    try {
      await streamChat({ leagueId, rosterId, messages: history }, onEvent, controller.signal)
      updateLast((m) => ({ ...m, pending: false, error: m.error ?? (m.content ? undefined : 'No answer came back. Try again.') }))
    } catch (e) {
      if (e instanceof DOMException && e.name === 'AbortError') return
      const message = e instanceof ApiError ? e.message : 'The assistant had a problem. Try again.'
      updateLast((m) => ({ ...m, pending: false, error: message }))
    }
  }

  const onSubmit = (e: FormEvent) => {
    e.preventDefault()
    void ask(draft)
  }

  const suggestions = rosterId === undefined ? SUGGESTIONS_WITHOUT_TEAM : SUGGESTIONS_WITH_TEAM
  return (
    <div className="chat">
      {messages.length === 0 && (
        <div className="chat-intro">
          <p className="muted">
            Ask about your league in plain English. The assistant looks things up with the window projector and trade
            engine, then explains what it found.
          </p>
          {rosterId === undefined && (
            <p className="muted small">Pick your team on the Trade ideas page to get trade advice.</p>
          )}
          <div className="chat-suggestions">
            {suggestions.map((s) => (
              <button key={s} type="button" className="chat-suggestion" onClick={() => void ask(s)}>
                {s}
              </button>
            ))}
          </div>
        </div>
      )}

      <ol className="chat-log" aria-label="Conversation" aria-live="polite">
        {messages.map((m, i) => (
          <li key={i} className={`chat-message chat-${m.role}`}>
            {m.role === 'user' ? (
              <p>{m.content}</p>
            ) : (
              <>
                {m.steps && m.steps.length > 0 && (
                  <ul className="chat-steps" aria-label="What the assistant looked up">
                    {m.steps.map((s) => (
                      <li key={s.id} className={s.done ? (s.ok ? 'is-done' : 'is-failed') : 'is-running'} title={s.summary}>
                        {TOOL_LABELS[s.name] ?? s.name}
                        {s.done && !s.ok && ' (failed)'}
                      </li>
                    ))}
                  </ul>
                )}
                {m.content && <div className="chat-text">{renderMarkdown(m.content)}</div>}
                {m.pending && !m.content && <p className="muted small chat-thinking">Thinking…</p>}
                {m.error && <p className="field-error">{m.error}</p>}
                {!m.pending && m.costUsd != null && (
                  <p className="muted small chat-cost">Cost of this answer: ${m.costUsd.toFixed(3)}</p>
                )}
              </>
            )}
          </li>
        ))}
      </ol>
      <div ref={end} />

      <form className="chat-form" onSubmit={onSubmit}>
        <label htmlFor="chat-input" className="visually-hidden">
          Ask the assistant
        </label>
        <input
          id="chat-input"
          className="text-input"
          value={draft}
          maxLength={500}
          placeholder="Who should I trade my RB2 to?"
          autoComplete="off"
          onChange={(e) => setDraft(e.target.value)}
        />
        <button type="submit" className="button button-primary" disabled={busy || !draft.trim()}>
          {busy ? 'Answering…' : 'Ask'}
        </button>
      </form>
      <p className="muted small chat-note">
        Answers use this app&apos;s projections and FantasyCalc values, which can lag the news. Powered by Claude.
      </p>
    </div>
  )
}

function apply(m: Message, event: AssistantEvent): Message {
  switch (event.type) {
    case 'text':
      return { ...m, content: m.content + event.text }
    case 'tool_call':
      return { ...m, steps: [...(m.steps ?? []), { id: event.id, name: event.name, done: false, ok: true }] }
    case 'tool_result':
      return {
        ...m,
        steps: (m.steps ?? []).map((s) => (s.id === event.id ? { ...s, done: true, ok: event.ok, summary: event.summary } : s)),
      }
    case 'done':
      return { ...m, costUsd: event.costUsd }
    case 'error':
      return { ...m, error: event.message }
    default:
      return m
  }
}
