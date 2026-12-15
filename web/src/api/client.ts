import type { ProblemDetail, ProjectionResponse, TradesResponse, UserLeaguesResponse } from './types'

/** An API failure with a message that is safe to show as-is. */
export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.name = 'ApiError'
    this.status = status
  }

  get isNotFound(): boolean {
    return this.status === 404
  }
}

const NETWORK_MESSAGE = "Can't reach the Dynasty Window API. Check your connection and try again."

/** GETs JSON from the API, turning problem responses and network failures into an ApiError. */
export async function getJson<T>(path: string, init?: RequestInit, fetchImpl: typeof fetch = fetch): Promise<T> {
  let response: Response
  try {
    response = await fetchImpl(path, { ...init, headers: { Accept: 'application/json', ...init?.headers } })
  } catch (e) {
    if (e instanceof DOMException && e.name === 'AbortError') throw e
    throw new ApiError(0, NETWORK_MESSAGE)
  }
  if (!response.ok) {
    throw new ApiError(response.status, await problemMessage(response))
  }
  return (await response.json()) as T
}

async function problemMessage(response: Response): Promise<string> {
  try {
    const problem = (await response.json()) as ProblemDetail
    if (problem.detail) return problem.detail
    if (problem.title) return problem.title
  } catch {
    // Not a problem document (e.g. a proxy error page); fall through to a generic message.
  }
  if (response.status >= 500) return 'The server had a problem. Try again in a minute.'
  return `Request failed (${response.status}).`
}

export const api = {
  userLeagues: (username: string, signal?: AbortSignal) =>
    getJson<UserLeaguesResponse>(`/api/users/${encodeURIComponent(username)}/leagues`, { signal }),
  projection: (leagueId: string, signal?: AbortSignal) =>
    getJson<ProjectionResponse>(`/api/leagues/${encodeURIComponent(leagueId)}/projection`, { signal }),
  trades: (leagueId: string, rosterId: number, signal?: AbortSignal) =>
    getJson<TradesResponse>(`/api/leagues/${encodeURIComponent(leagueId)}/trades?rosterId=${rosterId}`, { signal }),
}
