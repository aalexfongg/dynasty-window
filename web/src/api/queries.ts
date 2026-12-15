import { QueryClient, useQuery } from '@tanstack/react-query'
import { ApiError, api } from './client'

export function createQueryClient(): QueryClient {
  return new QueryClient({
    defaultOptions: {
      queries: {
        // League data changes slowly and the API caches upstream for 15+ minutes, so cached results are
        // shown instantly on revisits and refreshed in the background after five minutes.
        staleTime: 5 * 60_000,
        gcTime: 60 * 60_000,
        refetchOnWindowFocus: false,
        // The API already retries upstream calls with backoff. Retry here only for network blips, and
        // never for a 4xx (an unknown username won't appear on a second try).
        retry: (failureCount, error) =>
          failureCount < 2 && !(error instanceof ApiError && error.status >= 400 && error.status < 500),
      },
    },
  })
}

export const queryKeys = {
  userLeagues: (username: string) => ['userLeagues', username.toLowerCase()] as const,
  projection: (leagueId: string) => ['projection', leagueId] as const,
  trades: (leagueId: string, rosterId: number) => ['trades', leagueId, rosterId] as const,
}

export function useUserLeagues(username: string | null) {
  return useQuery({
    queryKey: queryKeys.userLeagues(username ?? ''),
    queryFn: ({ signal }) => api.userLeagues(username!, signal),
    enabled: !!username,
  })
}

export const projectionQuery = (leagueId: string) => ({
  queryKey: queryKeys.projection(leagueId),
  queryFn: ({ signal }: { signal?: AbortSignal }) => api.projection(leagueId, signal),
})

export function useProjection(leagueId: string) {
  return useQuery(projectionQuery(leagueId))
}

/** Trade suggestions for one roster. Waits until the roster is known (it comes from the projection). */
export function useTrades(leagueId: string, rosterId: number | undefined) {
  return useQuery({
    queryKey: queryKeys.trades(leagueId, rosterId ?? -1),
    queryFn: ({ signal }) => api.trades(leagueId, rosterId!, signal),
    enabled: rosterId !== undefined,
  })
}
