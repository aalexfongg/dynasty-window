export type ServiceStatus = 'UP' | 'DOWN' | 'UNKNOWN'

/** Asks the API for its health so the UI can show whether the backend is reachable. */
export async function fetchApiStatus(fetchImpl: typeof fetch = fetch): Promise<ServiceStatus> {
  try {
    const response = await fetchImpl('/api/actuator/health')
    if (!response.ok) return 'DOWN'
    const body = (await response.json()) as { status?: string }
    return body.status === 'UP' ? 'UP' : 'DOWN'
  } catch {
    return 'DOWN'
  }
}
