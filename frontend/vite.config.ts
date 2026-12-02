import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

const origin = process.env.VERIFIAI_DEV_API ?? 'http://127.0.0.1:8080'
const proxy = {
  '/api/v1': {
    target: origin,
    configure(server: { on: (event: 'proxyRes', handler: (response: { headers: Record<string, unknown> }) => void) => void }) {
      server.on('proxyRes', response => { delete response.headers['www-authenticate'] })
    },
  },
  '/v3/api-docs': origin,
  '/swagger-ui': origin,
}

export default defineConfig({
  plugins: [react()],
  server: { proxy },
  preview: { proxy },
  test: { environment: 'jsdom', setupFiles: ['./src/test-setup.ts'], include: ['src/**/*.test.{ts,tsx}'] },
})
