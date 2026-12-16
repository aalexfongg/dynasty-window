import { ApiError } from './client'
import { SseParser } from '../lib/sse'

// The trade assistant is served by the Python analytics service under /assistant (proxied like /api).

export interface AssistantStatus {
  enabled: boolean
  model: string | null
  rateLimit: { requests: number; windowSeconds: number }
}

export interface ChatTurn {
  role: 'user' | 'assistant'
  content: string
}

export type AssistantEvent =
  | { type: 'text'; text: string }
  | { type: 'tool_call'; id: string; name: string; input: Record<string, unknown> }
  | { type: 'tool_result'; id: string; name: string; ok: boolean; summary: string }
  | {
      type: 'done'
      model: string
      costUsd: number | null
      usage: { inputTokens: number; outputTokens: number; cacheReadTokens: number; cacheWriteTokens: number; modelCalls: number }
    }
  | { type: 'error'; message: string }

/** Whether the assistant is set up. Any failure (no analytics service, no key) reads as disabled. */
export async function assistantStatus(signal?: AbortSignal): Promise<AssistantStatus> {
  try {
    const response = await fetch('/assistant/status', { signal, headers: { Accept: 'application/json' } })
    if (!response.ok) return DISABLED
    const body = (await response.json()) as Partial<AssistantStatus>
    return body.enabled === true ? (body as AssistantStatus) : DISABLED
  } catch {
    return DISABLED
  }
}

const DISABLED: AssistantStatus = { enabled: false, model: null, rateLimit: { requests: 0, windowSeconds: 0 } }

/** Sends the conversation and calls `onEvent` for each streamed event until the answer is done. */
export async function streamChat(
  request: { leagueId: string; rosterId: number | undefined; messages: ChatTurn[] },
  onEvent: (event: AssistantEvent) => void,
  signal?: AbortSignal,
): Promise<void> {
  const body = JSON.stringify({ leagueId: request.leagueId, rosterId: request.rosterId ?? null, messages: request.messages })
  let response: Response
  try {
    response = await fetch('/assistant/chat', {
      method: 'POST',
      signal,
      headers: {
        'Content-Type': 'application/json',
        Accept: 'text/event-stream',
        ...(await bodyHashHeader(body)),
      },
      body,
    })
  } catch (e) {
    if (e instanceof DOMException && e.name === 'AbortError') throw e
    throw new ApiError(0, "Can't reach the assistant. Check your connection and try again.")
  }
  if (!response.ok || !response.body) {
    throw new ApiError(response.status, await detail(response))
  }
  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
  const parser = new SseParser()
  for (;;) {
    const { value, done } = await reader.read()
    if (done) break
    for (const event of parser.push(value)) onEvent(event as AssistantEvent)
  }
}

/**
 * On AWS, CloudFront signs each request to the assistant's Lambda Function URL (origin access control), and Lambda
 * only accepts a signed POST when the client sends the SHA-256 of the body. Harmless elsewhere. Browsers expose
 * crypto.subtle only on HTTPS and localhost; without it, the header is left out.
 */
export async function bodyHashHeader(body: string): Promise<Record<string, string>> {
  if (typeof crypto === 'undefined' || !crypto.subtle) return {}
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(body))
  const hex = Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, '0')).join('')
  return { 'x-amz-content-sha256': hex }
}

async function detail(response: Response): Promise<string> {
  try {
    const body = (await response.json()) as { detail?: unknown }
    if (typeof body.detail === 'string') return body.detail
  } catch {
    // Fall through.
  }
  return response.status === 429 ? 'Too many questions. Try again in a few minutes.' : 'The assistant had a problem. Try again.'
}
