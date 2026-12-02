import { expect, test, type Page } from '@playwright/test'
import { mkdir } from 'node:fs/promises'
import type { EvaluationRun } from '../src/contracts'

async function signIn(page: Page, candidate = 'candidate') {
  const secretName = candidate === 'candidate' ? 'VERIFIAI_CANDIDATE_PASSWORD' : 'VERIFIAI_SECOND_CANDIDATE_PASSWORD'
  const password = process.env[secretName]
  if (!password) throw new Error(`Set ${secretName} for local browser verification`)
  await page.getByLabel('Username').fill(candidate)
  await page.getByLabel('Password').fill(password)
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
}

async function screenshot(page: Page, filename: string) {
  if (process.env.VERIFIAI_BROWSER_SCREENSHOTS !== '1') return
  await mkdir('../docs/screenshots', { recursive: true })
  await page.screenshot({ path: `../docs/screenshots/${filename}.png`, animations: 'disabled',
    fullPage: filename === 'mobile-overview' || filename.startsWith('evaluation-') })
}

test('candidate can update a preference, inspect evidence and open persisted evaluation', async ({ page }) => {
  const uncaught: string[] = []
  page.on('pageerror', error => uncaught.push(error.message))
  await page.goto('/#/candidate')
  await expect(page.getByRole('heading', { name: 'Sign in to your workspace' })).toBeVisible()
  await page.getByLabel('Username').fill('candidate')
  await page.getByLabel('Password').fill('invalid-test-password')
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
  await expect(page.getByRole('alert')).toBeVisible()
  await signIn(page)
  await expect(page.getByRole('heading', { name: 'Candidate workspace' })).toBeVisible()
  await page.getByLabel('Describe your search').fill('Prefer Pune.')
  await page.getByRole('button', { name: 'Apply preference message' }).click()
  await expect(page.getByRole('heading', { name: 'Effective preferences' })).toBeVisible()
  await expect(page.locator('.rule-summary').filter({ hasText: 'Location' }).getByText(/\bPune\b/).first()).toBeVisible()
  await expect(page.getByText('Preference state saved.')).toBeVisible()
  await screenshot(page, 'candidate-workspace')

  await page.getByRole('navigation').getByRole('link', { name: 'Recommendations', exact: true }).click()
  const start = page.waitForResponse(response => response.url().endsWith('/api/v1/recommendations/runs') && response.request().method() === 'POST')
  await page.getByRole('button', { name: 'Run recommendations' }).click()
  const created = await start
  expect(created.status()).toBe(201)
  const freshRun = await created.json() as { id: string }
  await expect(page).toHaveURL(new RegExp(`run=${freshRun.id}$`))
  await expect(page.getByRole('button', { name: /needs verification/i })).toBeVisible({ timeout: 45_000 })
  await page.getByRole('button', { name: /rejected/i }).click()
  await page.getByRole('link', { name: 'Inspect decision' }).first().click()
  await expect(page.getByRole('heading', { name: 'Constraint results' })).toBeVisible()
  await expect(page.getByRole('heading', { name: 'Explanation and evidence' })).toBeVisible()
  const ownedDecision = page.url()
  await screenshot(page, 'decision-inspector')

  await page.getByLabel('Optional note').fill('Synthetic browser verification')
  await page.getByRole('button', { name: 'Submit feedback' }).click()
  await expect(page.getByText('Feedback saved.')).toBeVisible()
  await page.getByRole('navigation', { name: 'Main navigation' }).getByRole('link', { name: 'Feedback history' }).click()
  const latestFeedback = page.getByRole('listitem').filter({ hasText: 'Synthetic browser verification' }).first()
  await expect(latestFeedback).toBeVisible()
  await latestFeedback.getByRole('button', { name: 'Withdraw feedback' }).click()
  await expect(latestFeedback.getByText(/Withdrawn/)).toBeVisible()

  await page.getByRole('navigation').getByRole('link', { name: 'Evaluation dashboard' }).click()
  await expect(page.getByRole('heading', { name: 'Retrieval quality' })).toBeVisible({ timeout: 20_000 })
  const heldOut = page.getByRole('option', { name: /held.out/i }).first()
  const heldOutId = await heldOut.getAttribute('value')
  if (!heldOutId) throw new Error('Held-out evaluation run is missing')
  await page.getByLabel('Evaluation run').selectOption(heldOutId)
  await expect(page.getByRole('region', { name: /Chart of precision and recall/ })).toBeVisible()
  await expect.poll(() => page.evaluate(id => performance.getEntriesByType('resource')
    .some(resource => resource.name.endsWith('/evaluations/runs/' + id)), heldOutId)).toBe(true)
  await screenshot(page, 'evaluation-dashboard')

  await page.getByRole('button', { name: 'Sign out' }).click()
  await signIn(page, 'candidate2')
  await page.evaluate(hash => { window.location.hash = hash }, new URL(ownedDecision).hash)
  await expect(page.getByRole('alert')).toBeVisible()
  await expect(page.getByRole('heading', { name: 'Explanation and evidence' })).toHaveCount(0)
  expect(uncaught).toEqual([])
})

test('evaluation history shows the recorded metrics for each suite on desktop and mobile', async ({ page }) => {
  await page.goto('/#/evaluation')
  await expect(page.getByRole('heading', { name: 'Sign in to your workspace' })).toBeVisible()
  await signIn(page)
  const selector = page.getByLabel('Evaluation run')
  await expect(selector).toBeVisible()
  const listing = await page.request.get('/api/v1/evaluations/runs?limit=20')
  expect(listing.status()).toBe(200)
  const { items } = await listing.json() as { items: EvaluationRun[] }
  const retrieval = items.filter(run => run.status === 'SUCCEEDED' && run.metrics.some(metric => metric.precisionAtK != null))
    .sort((left, right) => Date.parse(right.completedAt!) - Date.parse(left.completedAt!))
  const latest = retrieval[0]
  const heldOut = retrieval.find(run => run.split === 'held-out')
  const critical = items.find(run => run.split === 'critical' && run.status === 'SUCCEEDED')
  if (!latest || !heldOut || !critical) throw new Error('Publish held-out and critical evaluations before running this test')

  await expect(selector).toHaveValue(latest.id)
  await expect(selector).not.toContainText(/elip/i)
  await selector.selectOption(heldOut.id)
  await expect(page.getByRole('option', { name: /Recommendation Quality Benchmark · Held-out/ }).first()).toBeAttached()
  const comparison = page.getByRole('region', { name: 'Ranking comparison' })
  for (const label of ['Precision@10', 'Recall@10', 'NDCG@10', 'Median retrieval', 'P95 retrieval', 'Relevant-result coverage']) {
    await expect(comparison.getByRole('columnheader', { name: label })).toBeVisible()
  }
  await expect(page.getByRole('heading', { name: 'Business rule validation' })).toHaveCount(0)
  await expect(page.getByRole('region', { name: /Chart of precision and recall/ })).toBeVisible()
  await screenshot(page, 'evaluation-dashboard')

  await selector.selectOption(critical.id)
  await expect(page.getByRole('heading', { name: 'Retrieval quality' })).toHaveCount(0)
  const validation = page.locator('.card').filter({ has: page.getByRole('heading', { name: 'Business rule validation' }) })
  await expect(validation.getByText('Total scenarios')).toBeVisible()
  await expect(validation.getByText('Pass rate')).toBeVisible()
  await expect(validation.getByText('Constraint violations', { exact: true })).toBeVisible()
  await expect(validation.getByText('Failure categories')).toBeVisible()
  expect((await validation.locator('.fact').filter({ hasText: 'Total scenarios' }).locator('dd').textContent())?.trim()).toBe(String(critical.scenarioCount))
  const evidence = page.locator('.card').filter({ has: page.getByRole('heading', { name: 'Explanation grounding' }) })
  await expect(evidence.getByText('Evidence-backed claims')).toBeVisible()
  await expect(evidence.getByText('Evidence verification failures')).toBeVisible()
  await expect(evidence.getByText('Tampering detected')).toBeVisible()
  await screenshot(page, 'evaluation-critical')

  await page.getByText('Run configuration', { exact: true }).click()
  await expect(page.getByText(critical.datasetVersion, { exact: true })).toBeVisible()
  await expect(page.getByText(critical.datasetDigest, { exact: true })).toBeVisible()
  await page.getByText('Run configuration', { exact: true }).click()
  await page.getByRole('button', { name: 'Scenario results' }).click()
  await page.locator('.case summary').first().click()
  await expect(page.getByText('Expected', { exact: true }).first()).toBeVisible()

  await page.setViewportSize({ width: 390, height: 844 })
  await page.getByRole('button', { name: /^Failures/ }).click()
  await expect(validation).toBeVisible()
  await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
  await page.evaluate(() => window.scrollTo(0, 0))
  await screenshot(page, 'evaluation-mobile')
  await selector.selectOption(heldOut.id)
  await expect(comparison).toBeVisible()
  await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
  expect(await comparison.evaluate(element => element.scrollWidth > element.clientWidth)).toBe(true)

  const archivedFailure = items.find(run => run.split === 'critical' && run.failures.some(item => item.category === 'EVIDENCE'))
  if (archivedFailure) {
    await selector.selectOption(archivedFailure.id)
    await expect(validation.locator('.failure-categories').getByText('Explanation grounding')).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Retrieval quality' })).toHaveCount(0)
  }
})

test('public VerifiAI pages present independent product branding', async ({ page }) => {
  for (const [path, heading] of [
    ['overview', 'VerifiAI workspace'], ['demo', 'Interactive demo'], ['measurements', 'Evaluation results'],
    ['case-study', 'Technical case study'], ['guide', 'Architecture and API'], ['signup', 'Create your candidate account'],
  ]) {
    await page.goto('/#/' + path)
    await expect(page.getByRole('heading', { name: heading, exact: true })).toBeVisible()
    await expect(page.locator('main')).not.toContainText(/\belip\b/i)
  }
})

test('a pending run rejects repeated clicks and survives a page refresh', async ({ page }) => {
  await page.goto('/#/recommendations')
  await expect(page.getByRole('heading', { name: 'Sign in to your workspace' })).toBeVisible()
  await signIn(page)
  const submit = page.locator('.run-actions button')
  await expect(submit).toHaveText('Run recommendations')
  const { promise: delivered, resolve: release } = Promise.withResolvers<void>()
  const { promise: stored, resolve: record, reject } = Promise.withResolvers<{ id: string, status: string }>()
  let posts = 0
  await page.route('**/api/v1/recommendations/runs', async route => {
    if (route.request().method() !== 'POST') {
      await route.continue()
      return
    }
    posts++
    try {
      const response = await route.fetch()
      expect(response.status()).toBe(201)
      record(await response.json())
      await delivered
      await route.fulfill({ response }).catch(() => undefined)
    } catch (error) {
      reject(error)
      await route.abort()
    }
  })
  try {
    await submit.click()
    await expect(submit).toBeDisabled()
    await submit.evaluate((button: HTMLButtonElement) => button.click())
    await expect(page.getByText('Retrieving and validating opportunities…')).toBeVisible()
    const run = await stored
    expect(run.status).toBe('SUCCEEDED')
    await page.reload()
    await expect(page.locator('.run-list a[href$="' + run.id + '"]')).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Run outcomes' })).toBeVisible()
    expect(posts).toBe(1)
  } finally {
    release()
  }
})

test('overview remains usable at a 390 pixel viewport', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'VerifiAI workspace' })).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390)
  await screenshot(page, 'mobile-overview')
})

test('desktop overview communicates the recommendation workflow', async ({ page }) => {
  await page.goto('/')
  await expect(page.getByRole('heading', { name: 'VerifiAI workspace' })).toBeVisible()
  await expect(page.getByText('Deterministic mode')).toBeVisible()
  await expect(page.getByRole('heading', { name: 'Explore the workflows' })).toBeVisible()
  await screenshot(page, 'overview')
})

test('signed-in workspace fits device widths and expires after thirty minutes', async ({ page }) => {
  await page.clock.install()
  await page.goto('/#/candidate')
  await page.keyboard.press('Tab')
  await expect(page.getByRole('link', { name: 'Skip to content' })).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(page.getByRole('main')).toBeFocused()
  await signIn(page)
  await expect(page.getByRole('heading', { name: 'Candidate workspace' })).toBeVisible()
  for (const width of [1440, 1024, 768, 390]) {
    await page.setViewportSize({ width, height: 900 })
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
    await expect(page.getByLabel('Describe your search')).toBeVisible()
  }
  await screenshot(page, 'mobile-candidate-audit')
  await page.clock.fastForward(30 * 60 * 1000 + 1000)
  await expect(page.getByText('Your session expired. Sign in again.')).toBeVisible()
  await expect(page.getByRole('heading', { name: 'Candidate workspace' })).toHaveCount(0)
})
