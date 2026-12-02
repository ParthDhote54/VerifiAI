import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { App } from './app'
import { ApiError, createApi } from './api'
import type { Api } from './api'
import { CandidateWorkspace } from './candidate'
import type { DecisionDetails, EvaluationRun, Feedback, Job, PreferenceState, Profile, Run } from './contracts'
import { EvaluationDashboard } from './evaluation'
import { FeedbackForm } from './feedback'
import { sourceHref } from './format'
import { DecisionInspector } from './inspector'
import { Recommendations } from './recommendations'

const now = '2026-12-01T07:00:00Z'
const profile: Profile = { id: 'candidate-id', name: 'Synthetic Candidate', experienceYears: 0, skills: ['java'], version: 1, createdAt: now, updatedAt: now }
const state: PreferenceState = { version: 4, rules: [], clarifications: [] }
const job: Job = {
  id: 'job-id', contentHash: 'a'.repeat(64), createdAt: now, updatedAt: now,
  details: {
    source: { name: 'example', externalId: 'S-backend', synthetic: true, url: null },
    originalTitle: 'Backend Engineering Intern', originalDescription: '<img src=x onerror="alert(1)">',
    facts: {
      title: 'backend engineering intern', company: 'synthetic company', description: null, role: 'BACKEND',
      employmentType: 'INTERNSHIP', companyType: 'PRODUCT', industry: null, location: 'pune', workMode: 'REMOTE',
      experienceLevel: null, minYears: 0, maxYears: null, compensation: null, skills: ['java'], postedAt: now, expiresAt: null,
    },
  },
}
const recommendation: DecisionDetails = {
  runId: 'run-id', candidateId: profile.id, preferenceVersion: 4, createdAt: now, finalRank: null, context: null, job,
  decision: {
    outcome: 'NEEDS_VERIFICATION', reasons: [{ code: 'MISSING_COMPENSATION', field: 'compensation', recordedValue: null, state: 'UNKNOWN' }],
  },
  ranking: { score: .8, components: { retrieval: .8, preferenceMatch: null } },
  explanation: { summary: 'Compensation must be verified.', claims: [{
    id: 'claim-1', type: 'UNKNOWN', text: 'Compensation is unavailable.', jobField: 'compensation', preferenceField: 'COMPENSATION',
    evidence: [{ field: 'compensation', value: null, jobId: job.id, source: 'example', sourceId: 'S-backend', sourceVersion: job.contentHash, verificationStatus: 'FIELD_MISSING' }],
  }] },
}
const run: Run = { id: recommendation.runId, preferenceVersion: 4, createdAt: now, finishedAt: now,
  elapsedMs: 130, mode: 'HYBRID', status: 'SUCCEEDED', errorCode: null,
  result: { embeddingModel: 'BGE', retrievalMs: 30, accepted: [], needsVerification: [recommendation], rejected: [] },
}
const evaluation: EvaluationRun = {
  id: 'evaluation-id', datasetVersion: 'evaluation-v1', datasetDigest: 'b'.repeat(64), codeVersion: 'commit', metricVersion: 'ranking-v1',
  split: 'held-out', startedAt: now, completedAt: now, status: 'SUCCEEDED', scenarioCount: 30, k: 10, auxiliary: {},
  embeddingModel: 'BGE', failures: [{ id: 'case-2', category: 'RANKING', message: 'Missed a relevant listing.' }], regressions: [],
  metrics: [{
    configuration: 'KEYWORD', precisionAtK: .3, recallAtK: .6, ndcgAtK: null, relevantCoverage: null, mrr: 1,
    hardViolationRate: 0, unsupportedClaimRate: null, medianLatencyMs: 10, p95LatencyMs: 20,
    medianRetrievalMs: null, p95RetrievalMs: null, errorRate: 0,
  }],
}

function stub(overrides: Partial<Api> = {}): Api {
  return { ...createApi(), profile: async () => profile, preferences: async () => state, ...overrides }
}

function mount(children: ReactNode) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  return render(<QueryClientProvider client={client}>{children}</QueryClientProvider>)
}

afterEach(() => { vi.unstubAllGlobals(); window.location.hash = '' })

describe('Candidate workflow', () => {
  it('sends the existing preference version and shows a clarification', async () => {
    const send = vi.fn().mockResolvedValue({ ...state, clarifications: ['Choose one city.'] })
    mount(<CandidateWorkspace api={stub({ sendPreference: send, preferenceHistory: async () => ({ items: [], page: 0, size: 10, total: 0 }) })}
      readOnly={false} />)
    const message = await screen.findByRole('textbox', { name: 'Describe your search' })
    fireEvent.change(message, { target: { value: 'Only Bengaluru or remote.' } })
    fireEvent.click(screen.getByRole('button', { name: 'Apply preference message' }))
    await screen.findByText('Choose one city.')
    expect(send).toHaveBeenCalledWith('Only Bengaluru or remote.', 4)
    expect(screen.getByText('Version 4')).toBeVisible()
  })

  it('keeps profile and preference writes disabled in read-only mode', async () => {
    mount(<CandidateWorkspace api={stub({ preferenceHistory: async () => ({ items: [], page: 0, size: 10, total: 0 }) })} readOnly />)
    expect(await screen.findByRole('textbox', { name: 'Display name' })).toHaveAttribute('readonly')
    expect(screen.queryByRole('button', { name: 'Save profile' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Apply preference message' })).not.toBeInTheDocument()
  })

  it('validates skill entries before creating a candidate profile', async () => {
    const createProfile = vi.fn().mockResolvedValue(profile)
    mount(<CandidateWorkspace api={stub({
      profile: async () => null, createProfile, preferenceHistory: async () => ({ items: [], page: 0, size: 10, total: 0 }),
    })} readOnly={false} />)
    fireEvent.change(await screen.findByRole('textbox', { name: 'Display name' }), { target: { value: 'Synthetic Candidate' } })
    const skills = screen.getByRole('textbox', { name: /^Skills/ })
    fireEvent.change(skills, { target: { value: 'x'.repeat(51) } })
    fireEvent.click(screen.getByRole('button', { name: 'Create profile' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('each at most 50 characters')
    expect(createProfile).not.toHaveBeenCalled()
    fireEvent.change(skills, { target: { value: 'java, spring boot, java' } })
    fireEvent.click(screen.getByRole('button', { name: 'Create profile' }))
    await waitFor(() => expect(createProfile).toHaveBeenCalledWith(expect.objectContaining({ skills: ['java', 'spring boot'] })))
  })
})

describe('Recommendation workflow', () => {
  it('shows uncertain opportunities and allows filtering', async () => {
    mount(<Recommendations runId={run.id} readOnly={false} api={stub({
      runs: async () => ({ items: [run], page: 0, size: 12, total: 1 }), run: async () => run,
    })} />)
    fireEvent.click(await screen.findByRole('button', { name: /Needs verification/ }))
    expect(screen.getByText('Backend Engineering Intern')).toBeVisible()
    fireEvent.change(screen.getByRole('textbox', { name: 'Filter by role, company or location' }), { target: { value: 'no match' } })
    expect(screen.getByText('No opportunities match your filter')).toBeVisible()
  })

  it('renders a stored evidence reference and keeps job description markup inert', async () => {
    mount(<DecisionInspector api={stub({ decision: async () => recommendation })} runId={run.id} jobId={job.id} readOnly />)
    expect(await screen.findByText('Compensation must be verified.')).toBeVisible()
    expect(screen.getByText('Field missing')).toBeVisible()
    expect(screen.getByText(job.details.originalDescription!)).toBeInTheDocument()
    expect(document.querySelector('img[src="x"]')).toBeNull()
    expect(sourceHref('javascript:alert(1)')).toBeUndefined()
    expect(sourceHref('https://user:password@example.test')).toBeUndefined()
  })

  it('keeps job feedback scoped to a single recommendation', async () => {
    const send = vi.fn().mockResolvedValue({
      id: 'feedback-id', runId: run.id, jobId: job.id, category: 'NOT_INTERESTED', scope: 'JOB',
      note: null, preferenceVersion: 4, createdAt: now, withdrawnAt: null, preferenceState: null,
    } satisfies Feedback)
    mount(<FeedbackForm api={stub({ sendFeedback: send })} runId={run.id} jobId={job.id} />)
    fireEvent.click(screen.getByRole('button', { name: 'Submit feedback' }))
    await screen.findByText('Feedback saved.')
    expect(send).toHaveBeenCalledWith(expect.objectContaining({ runId: run.id, jobId: job.id, category: 'NOT_INTERESTED', scope: 'JOB' }))
  })

  it('surfaces resource isolation errors without exposing a previous decision', async () => {
    mount(<DecisionInspector api={stub({ decision: async () => { throw new ApiError(404, 'Resource not found', 'isolation-check') } })}
      runId={run.id} jobId={job.id} readOnly />)
    expect(await screen.findByRole('alert')).toHaveTextContent('Resource not found')
    expect(screen.queryByText('Compensation must be verified.')).not.toBeInTheDocument()
  })
})

it('shows measured metrics and failed cases while hiding unmeasured columns', async () => {
  mount(<EvaluationDashboard api={stub({ evaluationRuns: async () => ({ items: [evaluation] }), evaluationRun: async () => evaluation })} />)
  const table = await screen.findByRole('table')
  expect(within(table).getByText('30%')).toBeVisible()
  expect(within(table).queryByRole('columnheader', { name: 'NDCG@10' })).not.toBeInTheDocument()
  expect(within(table).queryByRole('columnheader', { name: 'Unsupported claim rate' })).not.toBeInTheDocument()
  expect(screen.getByText('Missed a relevant listing.')).toBeVisible()
})

it('reports an unsuccessful sign-in', async () => {
  window.location.hash = '#/candidate'
  const fetch = vi.fn(async (url: string) => {
    if (url.endsWith('/about')) return new Response(JSON.stringify({ preferenceMode: 'DETERMINISTIC', embeddingMode: 'demo', readOnly: false }))
    if (url.endsWith('/auth/csrf')) return new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'fixture' }))
    return new Response(JSON.stringify({ message: 'Invalid username or password' }), { status: 401 })
  })
  vi.stubGlobal('fetch', fetch)
  mount(<App />)
  fireEvent.change(await screen.findByLabelText('Username'), { target: { value: 'candidate' } })
  fireEvent.change(screen.getByLabelText('Password'), { target: { value: 'invalid-fixture-password' } })
  fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))
  await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('Invalid username or password'))
  expect(fetch).toHaveBeenCalledWith('/api/v1/auth/login', expect.objectContaining({ method: 'POST', credentials: 'same-origin',
    headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'fixture' }) }))
})
