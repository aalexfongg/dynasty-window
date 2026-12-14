import { describe, expect, it, vi } from 'vitest'
import { json } from '../test/render'
import { ApiError, getJson } from './client'

const fetchReturning = (response: Response | Error) =>
  (response instanceof Error ? vi.fn().mockRejectedValue(response) : vi.fn().mockResolvedValue(response)) as unknown as typeof fetch

describe('getJson', () => {
  it('returns the parsed body on success', async () => {
    expect(await getJson('/api/x', undefined, fetchReturning(json({ ok: 1 })))).toEqual({ ok: 1 })
  })

  it("uses the problem response's detail as the message", async () => {
    const problem = json({ title: 'Data source unavailable', detail: 'Sleeper is unavailable right now', status: 503 }, 503)
    const error = await getJson('/api/x', undefined, fetchReturning(problem)).catch((e: unknown) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect((error as ApiError).status).toBe(503)
    expect((error as ApiError).message).toBe('Sleeper is unavailable right now')
  })

  it('flags 404s', async () => {
    const error = (await getJson('/api/x', undefined, fetchReturning(json({ title: 'Not found' }, 404))).catch((e: unknown) => e)) as ApiError
    expect(error.isNotFound).toBe(true)
    expect(error.message).toBe('Not found')
  })

  it('falls back to a generic message when the error body is not JSON', async () => {
    const error = (await getJson('/api/x', undefined, fetchReturning(new Response('<html>Bad gateway</html>', { status: 502 }))).catch(
      (e: unknown) => e,
    )) as ApiError
    expect(error.message).toBe('The server had a problem. Try again in a minute.')
  })

  it('turns network failures into a readable error', async () => {
    const error = (await getJson('/api/x', undefined, fetchReturning(new TypeError('Failed to fetch'))).catch((e: unknown) => e)) as ApiError
    expect(error.status).toBe(0)
    expect(error.message).toMatch(/Can't reach the Dynasty Window API/)
  })
})
