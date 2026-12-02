export interface Page<T> { items: T[]; page: number; size: number; total: number }

export interface About { preferenceMode: 'DETERMINISTIC' | 'LIVE_AI' | 'UNAVAILABLE'; embeddingMode: string; readOnly: boolean; embeddingModel?: string; aiReady?: boolean; preferenceModel?: string }
export type Onboarding = 'PROFILE' | 'PREFERENCES' | 'COMPLETE'
export interface Identity { id: string; username: string; displayName: string; candidateId: string | null; role: 'CANDIDATE' | 'ADMIN'; onboarding: Onboarding; expiresAt: string | null }
export interface PreferencePreview { draftId: string | null; state: PreferenceState }
export interface ProfileInput {
  headline?: string | null
  education?: string | null
  background?: string | null
  name: string
  experienceYears: number | null
  skills: string[]
  region?: string | null
  workAuthorizations?: string[] | null
}
export interface Profile extends ProfileInput { id: string; version: number; createdAt: string; updatedAt: string }

export type PreferenceField = 'ROLE' | 'EMPLOYMENT_TYPE' | 'SKILL' | 'EXPERIENCE_LEVEL' | 'COMPENSATION' |
  'LOCATION' | 'REMOTE_WORK' | 'COMPANY_TYPE' | 'INDUSTRY' | 'COMPANY' | 'WORK_AUTHORIZATION'
export type Strength = 'REQUIRED' | 'PREFERRED' | 'EXCLUDED' | 'CONDITIONAL'
export interface Money { amount: number; currency: string; period: string; kind: string }
export interface Rule { field: PreferenceField; strength: Strength; values: string[]; compensation: Money | null }
export interface Operation { kind: 'ADD' | 'UPDATE' | 'REMOVE' | 'REPLACE' | 'CLARIFY'; rule: Rule | null; evidence: string }
export interface PreferenceState { version: number; rules: Rule[]; clarifications: string[] }
export interface PreferenceEvent { version: number; operations: Operation[]; createdAt: string }

export interface JobFacts {
  title: string
  company: string
  description: string | null
  role: string | null
  employmentType: string | null
  companyType: string | null
  industry: string | null
  location: string | null
  workMode: string | null
  experienceLevel: string | null
  minYears: number | null
  maxYears: number | null
  compensation: Money | null
  skills: string[] | null
  postedAt: string | null
  expiresAt: string | null
}
export interface Job {
  id: string
  contentHash: string
  details: {
    facts: JobFacts
    source: { name: string; externalId: string; url: string | null; synthetic: boolean }
    originalTitle: string
    originalDescription: string | null
  }
  createdAt: string
  updatedAt: string
}
export type Outcome = 'ACCEPTED' | 'REJECTED' | 'NEEDS_VERIFICATION'
export type ConstraintState = 'PASS' | 'FAIL' | 'UNKNOWN' | 'NOT_APPLICABLE'
export interface Reason {
  code: string
  field: string
  recordedValue: string | null
  match?: 'YES' | 'NO' | 'UNKNOWN'
  state?: ConstraintState
  preferenceField?: string | null
  mandatory?: boolean
  expectedValue?: string | null
}
export interface Decision { outcome: Outcome; reasons: Reason[] }
export interface Ranking {
  score: number
  components: Record<string, number | null>
}
export interface Evidence {
  field: string
  value: unknown
  jobId: string
  source: string
  sourceId: string
  sourceVersion: string
  verificationStatus: string
}
export interface Explanation {
  summary: string
  claims: Array<{ id: string; type: string; text: string; jobField: string; preferenceField: string | null; evidence: Evidence[] }>
}
export interface Recommendation { job: Job; decision: Decision; ranking: Ranking | null; explanation?: Explanation | null }
export interface DecisionDetails extends Recommendation {
  runId: string
  candidateId: string
  preferenceVersion: number
  createdAt: string
  preliminaryRank?: number | null
  finalRank: number | null
  context: {
    candidateProfileVersion: number | null
    validationVersion: string | null
    retrievalMode: string
    requestedLimit: number | null
    embeddingModel: string | null
    rankingProfile: string | null
    preferenceModel?: string | null
    explanationVersion?: string | null
    candidateSnapshot?: Pick<ProfileInput, 'experienceYears' | 'skills' | 'region' | 'workAuthorizations'>
  } | null
}
export type RetrievalMode = 'KEYWORD' | 'SEMANTIC' | 'HYBRID' | 'HYBRID_IMPROVED'
export interface RunSummary {
  id: string
  preferenceVersion: number
  mode: RetrievalMode
  status: 'RUNNING' | 'SUCCEEDED' | 'FAILED'
  errorCode: string | null
  createdAt: string
  finishedAt: string | null
  elapsedMs: number | null
}
export interface Run extends RunSummary {
  result: {
    embeddingModel: string
    retrievalMs: number
    accepted: Recommendation[]
    needsVerification: Recommendation[]
    rejected: Recommendation[]
  } | null
}

export const feedbackCategories = ['INTERESTED', 'NOT_INTERESTED', 'IRRELEVANT_ROLE', 'INSUFFICIENT_COMPENSATION',
  'INCORRECT_LOCATION', 'INCORRECT_EXPERIENCE', 'UNWANTED_COMPANY', 'UNWANTED_COMPANY_CATEGORY',
  'INCORRECT_EXPLANATION', 'DUPLICATE', 'EXPIRED', 'OTHER'] as const
export type FeedbackCategory = typeof feedbackCategories[number]
export type FeedbackScope = 'JOB' | 'PREFERENCE'
export interface Feedback {
  id: string
  runId: string
  jobId: string
  category: FeedbackCategory
  scope: FeedbackScope
  note: string | null
  preferenceVersion: number
  createdAt: string
  withdrawnAt: string | null
  preferenceState: PreferenceState | null
}
export interface FeedbackInput {
  runId: string
  jobId: string
  idempotencyKey: string
  category: FeedbackCategory
  scope: FeedbackScope
  note: string
  expectedPreferenceVersion: number | null
}

export type EvaluationConfiguration = 'KEYWORD' | 'SEMANTIC' | 'HYBRID' | 'HYBRID_IMPROVED' | 'VALIDATED'
export interface EvaluationMetric {
  configuration: EvaluationConfiguration
  precisionAtK: number | null
  recallAtK: number | null
  ndcgAtK: number | null
  relevantCoverage: number | null
  mrr: number | null
  hardViolationRate: number | null
  unsupportedClaimRate: number | null
  medianLatencyMs: number | null
  p95LatencyMs: number | null
  medianRetrievalMs: number | null
  p95RetrievalMs: number | null
  errorRate: number | null
}
export interface EvaluationIssue { id: string; category: string; message: string; configuration?: EvaluationConfiguration }
export interface EvaluationCase {
  id: string
  category: string
  configuration?: EvaluationConfiguration
  outcome: string
  expected: unknown
  actual: unknown
}
export interface EvaluationRun {
  id: string
  datasetVersion: string
  datasetDigest: string
  metricVersion: string
  split: string
  codeVersion: string
  startedAt: string
  completedAt: string | null
  status: string
  scenarioCount: number
  k: number
  embeddingModel: string | null
  metrics: EvaluationMetric[]
  auxiliary: Record<string, number | null>
  failures: EvaluationIssue[]
  regressions: EvaluationIssue[]
  cases?: EvaluationCase[]
}
