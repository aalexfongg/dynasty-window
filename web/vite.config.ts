/// <reference types="vitest/config" />
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// In development, requests to /api (and /actuator, for health checks) are proxied to the Spring Boot
// service so the browser sees a single origin. The API's routes already start with /api, so paths pass
// through unchanged. /assistant goes to the Python analytics service, which hosts the trade assistant.
// Both targets are set by docker compose.
const apiTarget = process.env.API_PROXY_TARGET ?? 'http://localhost:8080'
const analyticsTarget = process.env.ANALYTICS_PROXY_TARGET ?? 'http://localhost:8000'

export default defineConfig({
  plugins: [react()],
  server: {
    host: true,
    port: 5173,
    proxy: {
      '/api': { target: apiTarget, changeOrigin: true },
      '/actuator': { target: apiTarget, changeOrigin: true },
      '/assistant': { target: analyticsTarget, changeOrigin: true },
    },
  },
  preview: {
    port: 4173,
  },
  test: {
    environment: 'jsdom',
    include: ['src/**/*.test.{ts,tsx}'],
    setupFiles: ['./src/test/setup.ts'],
  },
})
