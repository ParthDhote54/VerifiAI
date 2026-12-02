import { randomUUID } from 'node:crypto'
import { mkdir } from 'node:fs/promises'
import { expect, test, type Page } from '@playwright/test'
import type { Run } from '../src/contracts'

async function capture(page: Page, name: string) {
  if (process.env.VERIFIAI_BROWSER_SCREENSHOTS !== '1') return
  await mkdir('../docs/screenshots/product', { recursive: true })
  await page.screenshot({ path: `../docs/screenshots/product/${name}.png`, animations: 'disabled' })
}

async function startRun(page: Page) {
  const response = page.waitForResponse(result => result.url().endsWith('/recommendations/runs') && result.request().method() === 'POST')
  await page.getByRole('button', { name: 'Run recommendations' }).click()
  const created = await response
  expect(created.status()).toBe(201)
  const run = await created.json() as Run
  expect(run.status).toBe('SUCCEEDED')
  await expect(page).toHaveURL(new RegExp(`run=${run.id}$`))
  return run
}

test('new candidate registers, resumes onboarding, reviews all outcomes and signs back in', async ({ page }) => {
  const username = `candidate-${randomUUID().slice(0, 12)}`
  const password = randomUUID()
  await page.goto('/')
  await page.getByRole('link', { name: 'Sign Up', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Create your candidate account' })).toBeVisible()
  await capture(page, 'registration')
  await page.getByLabel('Display name').fill('Synthetic Browser Candidate')
  await page.getByLabel('Username', { exact: false }).fill(username)
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByLabel('Confirm password', { exact: true }).fill(password)
  await page.getByRole('button', { name: 'Sign up', exact: true }).click()
  await expect(page.getByText(/Step 1 of 2/)).toBeVisible()
  const identity = await page.request.get('/api/v1/auth/me')
  expect(await identity.json()).toMatchObject({ username, candidateId: expect.any(String), onboarding: 'PROFILE', role: 'CANDIDATE' })
  const blockedRun = await page.request.get('/api/v1/auth/csrf')
  const csrf = await blockedRun.json() as { headerName: string; token: string }
  expect((await page.request.post('/api/v1/recommendations/runs', { headers: { [csrf.headerName]: csrf.token }, data: { mode: 'HYBRID', limit: 10 } })).status()).toBe(409)
  await page.getByLabel('Professional headline').fill('Backend engineering student')
  await page.getByLabel('Experience in years').fill('0')
  await page.getByLabel(/^Skills/).fill('Java, Spring Boot, SQL')
  await page.getByRole('button', { name: 'Save and continue' }).click()
  await expect(page.getByText(/Step 2 of 2/)).toBeVisible()
  await page.reload()
  await expect(page.getByText(/Step 2 of 2/)).toBeVisible()
  await expect(page.getByLabel('Professional headline')).toHaveValue('Backend engineering student')
  await page.getByRole('button', { name: 'Backend internship', exact: true }).click()
  await page.getByRole('button', { name: 'Preview preferences' }).click()
  await expect(page.getByRole('heading', { name: 'Proposed preferences' })).toBeVisible()
  expect(await (await page.request.get('/api/v1/preferences')).json()).toMatchObject({ version: 0, rules: [] })
  await capture(page, 'onboarding-preview')
  await page.getByRole('button', { name: 'Save proposed preferences' }).click()
  await expect(page.getByText('Preference state saved.')).toBeVisible()
  const compensation = page.locator('.rule-summary').filter({ hasText: 'Compensation' })
  await compensation.getByRole('button', { name: 'Correct' }).click()
  await page.getByLabel('Minimum amount').fill('26000')
  await page.getByRole('button', { name: 'Save correction' }).click()
  await expect(page.locator('.badge').filter({ hasText: /^Version 2$/ })).toBeVisible()
  await page.getByRole('button', { name: 'Confirm preferences and continue' }).click()
  await expect(page.getByRole('heading', { name: 'Recommendations', exact: true })).toBeVisible()
  const first = await startRun(page)
  for (const [group, label] of [['accepted', 'Accepted'], ['needsVerification', 'Needs verification'], ['rejected', 'Rejected']] as const) {
    const sample = first.result?.[group][0]
    expect(sample).toBeTruthy()
    await page.getByRole('button', { name: new RegExp(`^${label}`) }).click()
    await page.getByRole('link', { name: 'Inspect decision' }).first().click()
    await expect(page.getByRole('heading', { name: 'Explanation and evidence' })).toBeVisible()
    await expect(page.getByText('Source version').first()).toBeVisible()
    if (group === 'rejected') {
      await page.getByLabel('Optional note').fill('Synthetic recommendation feedback')
      await page.getByRole('button', { name: 'Submit feedback' }).click()
      await expect(page.getByText('Feedback saved.')).toBeVisible()
    }
    await page.getByRole('link', { name: 'Back to recommendations' }).click()
  }
  await page.getByRole('navigation').getByRole('link', { name: 'Candidate workspace' }).click()
  await page.getByLabel('Describe your search').fill('Now require Pune only.')
  await page.getByRole('button', { name: 'Apply preference message' }).click()
  await expect(page.locator('.badge').filter({ hasText: /^Version 3$/ })).toBeVisible()
  await page.getByRole('navigation').getByRole('link', { name: 'Recommendations' }).click()
  const second = await startRun(page)
  expect(second.preferenceVersion).toBe(3)
  expect(await (await page.request.get(`/api/v1/recommendations/runs/${first.id}`)).json()).toEqual(first)
  await page.getByRole('button', { name: 'Sign out' }).click()
  await expect(page.getByRole('heading', { name: 'Sign in to your workspace' })).toBeVisible()
  expect((await page.request.get('/api/v1/auth/me')).status()).toBe(401)
  await page.getByLabel('Username').fill(username)
  await page.getByLabel('Password', { exact: true }).fill(password)
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Recommendations', exact: true })).toBeVisible()
  expect(await (await page.request.get('/api/v1/preferences')).json()).toMatchObject({ version: 3 })
})

test('two anonymous visitors can independently explore the recorded demo without API credentials', async ({ page, browser, baseURL }) => {
  await page.goto('/')
  await page.getByRole('link', { name: 'Try Interactive Demo', exact: true }).click()
  await expect(page.getByRole('heading', { name: 'Interactive demo' })).toBeVisible()
  await expect(page.getByRole('heading', { name: 'Original decision snapshot' })).toBeVisible()
  await page.getByText(/Senior Backend Engineering Intern/).click()
  await expect(page.getByText(/recorded minimum experience fails/i).first()).toBeVisible()
  await page.getByRole('button', { name: 'Require Pune' }).click()
  await expect(page.getByRole('heading', { name: 'Updated decision snapshot' })).toBeVisible()
  await expect(page.getByRole('region', { name: 'Held-out results table' })).toBeVisible()
  await capture(page, 'interactive-demo')
  const other = await browser.newContext({ baseURL })
  try {
    const visitor = await other.newPage()
    await visitor.goto('/#/demo')
    await expect(visitor.getByRole('heading', { name: 'Original decision snapshot' })).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Updated decision snapshot' })).toBeVisible()
    for (const context of [page.context(), other]) {
      expect((await context.request.get('/api/v1/candidates/me')).status()).toBe(401)
      expect((await context.request.get('/api/v1/evaluations/runs')).status()).toBe(401)
      const { headerName, token } = await (await context.request.get('/api/v1/auth/csrf')).json() as { headerName: string; token: string }
      expect((await context.request.post('/api/v1/jobs/import', { headers: { [headerName]: token }, data: { jobs: [] } })).status()).toBe(401)
    }
  } finally {
    await other.close()
  }
  await page.getByRole('button', { name: 'View original run' }).click()
  await expect(page.getByRole('heading', { name: 'Original decision snapshot' })).toBeVisible()
})
