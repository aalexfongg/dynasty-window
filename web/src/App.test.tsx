import { render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import App from './App'
import { fetchApiStatus } from './api'

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('App', () => {
  it('shows the API as UP when the health check succeeds', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(new Response(JSON.stringify({ status: 'UP' }), { status: 200 })),
    )
    render(<App />)
    expect(screen.getByRole('heading', { name: 'Dynasty Window' })).toBeInTheDocument()
    expect(await screen.findByText('UP')).toBeInTheDocument()
  })

  it('credits FantasyCalc', () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('{}', { status: 200 })))
    render(<App />)
    expect(screen.getByRole('link', { name: 'FantasyCalc' })).toBeInTheDocument()
  })
})

describe('fetchApiStatus', () => {
  it('reports DOWN when the request fails', async () => {
    const failingFetch = vi.fn().mockRejectedValue(new Error('network')) as unknown as typeof fetch
    expect(await fetchApiStatus(failingFetch)).toBe('DOWN')
  })

  it('reports DOWN on a non-2xx response', async () => {
    const errorFetch = vi
      .fn()
      .mockResolvedValue(new Response('', { status: 503 })) as unknown as typeof fetch
    expect(await fetchApiStatus(errorFetch)).toBe('DOWN')
  })
})
