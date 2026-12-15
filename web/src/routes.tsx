import type { QueryClient } from '@tanstack/react-query'
import type { RouteObject } from 'react-router'
import { projectionQuery } from './api/queries'
import { Layout, NotFound } from './components/Layout'
import LeaguePickerPage from './pages/LeaguePickerPage'

/** Route table, shared by the browser router and tests (which use a memory router). */
export const createRoutes = (queryClient: QueryClient): RouteObject[] => [
  {
    path: '/',
    element: <Layout />,
    children: [
      { index: true, element: <LeaguePickerPage /> },
      {
        // The projector pulls in the charting library, so it loads on demand to keep the picker light.
        path: 'leagues/:leagueId',
        lazy: async () => ({ Component: (await import('./pages/ProjectorPage')).default }),
        // Start fetching the projection while that code downloads, instead of after it renders. The loader
        // doesn't wait for the data, so the page still shows its skeleton (and any error) itself.
        loader: ({ params }) => {
          if (params.leagueId) void queryClient.prefetchQuery(projectionQuery(params.leagueId))
          return null
        },
      },
      {
        path: 'leagues/:leagueId/trades',
        lazy: async () => ({ Component: (await import('./pages/TradesPage')).default }),
        // The trades request needs your roster, which comes from the projection: start that fetch right away.
        loader: ({ params }) => {
          if (params.leagueId) void queryClient.prefetchQuery(projectionQuery(params.leagueId))
          return null
        },
      },
      { path: '*', element: <NotFound /> },
    ],
  },
]
