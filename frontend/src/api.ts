import type {
  About, DecisionDetails, EvaluationRun, Feedback, FeedbackInput, Operation, Page, PreferenceEvent, PreferenceState,
  Profile, ProfileInput, RetrievalMode, Run, RunSummary, Identity, Onboarding, PreferencePreview,
} from './contracts'

export class ApiError extends Error {
  constructor(readonly status: number, message: string, readonly correlationId?: string) { super(message) }
}

export function createApi(onUnauthorized = () => {}) {
  async function request<T>(path: string, method = 'GET', body?: unknown, signal?: AbortSignal): Promise<T> {
    const csrf = method === 'GET' ? null : await request<{ headerName: string; token: string }>('/auth/csrf')
    let response: Response
    try {
      response = await fetch('/api/v1' + path, {
        method, signal, redirect: 'error', credentials: 'same-origin', cache: 'no-store',
        headers: {
          Accept: 'application/json',
          ...(csrf ? { [csrf.headerName]: csrf.token } : {}),
          ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
        },
        body: body === undefined ? undefined : JSON.stringify(body),
      })
    } catch (error) {
      if (signal?.aborted) throw error
      throw new ApiError(0, 'The service could not be reached. Check that the VerifiAI stack is running.')
    }
    if (!response.ok) {
      if (response.status === 401 && !path.startsWith('/auth/')) onUnauthorized()
      const data = await response.json().catch(() => null) as { message?: string; correlationId?: string } | null
      const message = data?.message ?? (response.status >= 500
        ? 'The service could not complete this request. Try again in a moment.'
        : 'The service could not complete this request.')
      throw new ApiError(response.status, message, data?.correlationId ?? response.headers.get('x-correlation-id') ?? undefined)
    }
    if (response.status === 204) return undefined as T
    return response.json() as Promise<T>
  }

  return {
    about: (signal?: AbortSignal) => request<About>('/about', 'GET', undefined, signal),
    identity: async (signal?: AbortSignal) => {
      try { return await request<Identity>('/auth/me', 'GET', undefined, signal) }
      catch (error) { if (error instanceof ApiError && error.status === 401) return null; throw error }
    },
    login: (username: string, password: string) => request<Identity>('/auth/login', 'POST', { username, password }),
    register: (name: string, username: string, password: string) => request<Identity>('/auth/register', 'POST', { name, username, password }),
    logout: () => request<void>('/auth/logout', 'POST'),
    advance: (step: Onboarding, preferenceVersion?: number) => request<Identity>('/auth/onboarding', 'PUT', { step, preferenceVersion }),
    profile: async (signal?: AbortSignal) => {
      try { return await request<Profile>('/candidates/me', 'GET', undefined, signal) }
      catch (error) { if (error instanceof ApiError && error.status === 404) return null; throw error }
    },
    createProfile: (profile: ProfileInput) => request<Profile>('/candidates', 'POST', profile),
    updateProfile: (id: string, version: number, profile: ProfileInput) =>
      request<Profile>('/candidates/' + encodeURIComponent(id), 'PUT', { version, profile }),
    preferences: (signal?: AbortSignal) => request<PreferenceState>('/preferences', 'GET', undefined, signal),
    preferenceHistory: (page: number, signal?: AbortSignal) =>
      request<Page<PreferenceEvent>>('/preferences/history?page=' + page + '&size=10', 'GET', undefined, signal),
    sendPreference: (message: string, expectedVersion: number) =>
      request<PreferenceState>('/preferences/messages', 'POST', { message, expectedVersion }),
    previewPreference: (message: string, expectedVersion: number) =>
      request<PreferencePreview>('/preferences/preview', 'POST', { message, expectedVersion }),
    confirmPreference: (draftId: string) => request<PreferenceState>('/preferences/confirm', 'POST', { draftId }),
    changeRules: (operations: Operation[], expectedVersion: number) =>
      request<PreferenceState>('/preferences/operations', 'POST', { operations, expectedVersion }),
    run: (id: string, signal?: AbortSignal) =>
      request<Run>('/recommendations/runs/' + encodeURIComponent(id), 'GET', undefined, signal),
    runs: (page: number, signal?: AbortSignal) =>
      request<Page<RunSummary>>('/recommendations/runs?page=' + page + '&size=12', 'GET', undefined, signal),
    startRun: (mode: RetrievalMode, limit: number) => request<Run>('/recommendations/runs', 'POST', { mode, limit }),
    decision: (runId: string, jobId: string, signal?: AbortSignal) =>
      request<DecisionDetails>('/recommendations/runs/' + encodeURIComponent(runId) + '/decisions/' + encodeURIComponent(jobId), 'GET', undefined, signal),
    sendFeedback: (feedback: FeedbackInput) => request<Feedback>('/feedback', 'POST', feedback),
    feedback: (page: number, signal?: AbortSignal) =>
      request<Page<Feedback>>('/feedback?page=' + page + '&size=10', 'GET', undefined, signal),
    withdrawFeedback: (id: string) => request<Feedback | undefined>('/feedback/' + encodeURIComponent(id), 'DELETE'),
    evaluationRuns: (signal?: AbortSignal) =>
      request<{ items: EvaluationRun[] }>('/evaluations/runs?limit=20', 'GET', undefined, signal),
    evaluationRun: (id: string, signal?: AbortSignal) =>
      request<EvaluationRun>('/evaluations/runs/' + encodeURIComponent(id), 'GET', undefined, signal),
  }
}

export type Api = ReturnType<typeof createApi>
