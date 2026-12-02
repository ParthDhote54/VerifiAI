import { defineConfig } from '@playwright/test'
import { loadEnvFile } from 'node:process'

try { loadEnvFile('../.env') } catch (error) {
  if ((error as NodeJS.ErrnoException).code !== 'ENOENT') throw error
}

export default defineConfig({
  testDir: './browser',
  timeout: 100_000,
  workers: 1,
  reporter: 'line',
  use: {
    baseURL: process.env.VERIFIAI_BROWSER_URL ?? `http://127.0.0.1:${process.env.VERIFIAI_WEB_PORT ?? '5173'}`,
    channel: process.env.VERIFIAI_BROWSER_CHANNEL || undefined,
    viewport: { width: 1440, height: 1000 },
    headless: true,
    trace: 'off',
  },
})
