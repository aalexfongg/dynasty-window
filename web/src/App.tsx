import { QueryClientProvider } from '@tanstack/react-query'
import { useState } from 'react'
import { RouterProvider, createBrowserRouter } from 'react-router'
import { createQueryClient } from './api/queries'
import { createRoutes } from './routes'

export default function App() {
  const [client] = useState(createQueryClient)
  const [router] = useState(() => createBrowserRouter(createRoutes(client)))
  return (
    <QueryClientProvider client={client}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  )
}
