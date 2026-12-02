import { lazy, Suspense } from 'react'
import { Fact, Loading, PageCard } from './components'
import type { EvaluationCase, EvaluationRun } from './contracts'
import { configurationNames, milliseconds, percent, words } from './format'

const QualityChart = lazy(() => import('./quality-chart'))

const rankingColumns = [
  { key: 'precisionAtK', label: 'Precision', atK: true, format: percent },
  { key: 'recallAtK', label: 'Recall', atK: true, format: percent },
  { key: 'ndcgAtK', label: 'NDCG', atK: true, format: (value: number) => value.toFixed(3) },
  { key: 'relevantCoverage', label: 'Relevant-result coverage', format: percent },
  { key: 'medianRetrievalMs', label: 'Median retrieval', format: milliseconds },
  { key: 'p95RetrievalMs', label: 'P95 retrieval', format: milliseconds },
  { key: 'medianLatencyMs', label: 'Median ranking', format: milliseconds },
  { key: 'p95LatencyMs', label: 'P95 ranking', format: milliseconds },
  { key: 'hardViolationRate', label: 'Constraint violation rate', format: percent },
  { key: 'unsupportedClaimRate', label: 'Unsupported claim rate', format: percent },
  { key: 'errorRate', label: 'Evaluation error rate', format: percent },
] as const

export function hasRetrievalResults(run: EvaluationRun) {
  return run.metrics.some(metric => rankingColumns.some(column => column.key !== 'errorRate' && metric[column.key] != null))
}

export function RetrievalQuality({ metrics, k }: Pick<EvaluationRun, 'metrics' | 'k'>) {
  const columns = rankingColumns.filter(column => metrics.some(metric => metric[column.key] != null))
  const chartAvailable = metrics.some(metric => metric.precisionAtK != null || metric.recallAtK != null)
  return <PageCard title="Retrieval quality" description={`Ranking comparison for the top ${k} results per scenario.`}>
    {chartAvailable && <Suspense fallback={<Loading>Loading chart…</Loading>}><QualityChart metrics={metrics} k={k} /></Suspense>}
    <div className="table-wrapper ranking-comparison" tabIndex={0} role="region" aria-label="Ranking comparison">
      <table className="metrics-table">
        <thead><tr><th scope="col">Configuration</th>{columns.map(column =>
          <th key={column.key} scope="col">{column.label}{'atK' in column && '@' + k}</th>)}</tr></thead>
        <tbody>{metrics.map(metric => <tr key={metric.configuration}>
          <th scope="row">{configurationNames[metric.configuration]}</th>
          {columns.map(column => {
            const value = metric[column.key]
            return <td key={column.key}>{value == null ? 'Not recorded' : column.format(value)}</td>
          })}
        </tr>)}</tbody>
      </table>
    </div>
  </PageCard>
}

const categories: Record<string, string> = {
  RANKING: 'Ranking', EXTRACTION: 'Preference extraction', EVOLUTION: 'Preference retention',
  DECISION: 'Eligibility decisions', EVIDENCE: 'Explanation grounding', FAIRNESS: 'Fairness', DUPLICATE: 'Duplicate detection',
}

export function scenarioCategory(category: string) {
  return categories[category] ?? words(category)
}

export function BusinessValidation({ cases, auxiliary }: { cases: EvaluationCase[]; auxiliary: EvaluationRun['auxiliary'] }) {
  const passed = cases.filter(item => item.outcome === 'PASS').length
  const failed = cases.filter(item => item.outcome === 'FAIL').length
  const errors = cases.filter(item => item.outcome === 'ERROR').length
  const decisions = cases.filter(item => item.category === 'DECISION' && item.outcome !== 'ERROR' && item.expected === 'REJECTED')
  const failureCategories = new Map<string, number>()
  for (const item of cases) {
    if (item.outcome === 'FAIL' || item.outcome === 'ERROR') {
      failureCategories.set(item.category, (failureCategories.get(item.category) ?? 0) + 1)
    }
  }
  return <PageCard title="Business rule validation">
    <dl className="fact-list statistics">
      <Fact name="Total scenarios">{cases.length}</Fact>
      {passed + failed > 0 && <>
        <Fact name="Passed scenarios">{passed}</Fact>
        <Fact name="Failed scenarios">{failed}</Fact>
        <Fact name="Pass rate">{percent(passed / (passed + failed))}</Fact>
      </>}
      {errors > 0 && <Fact name="Execution errors">{errors}</Fact>}
      {decisions.length > 0 && <Fact name="Constraint violations">{decisions.filter(item => item.actual === 'ACCEPTED').length}</Fact>}
      {auxiliary.incorrectAcceptanceRate != null && <Fact name="Incorrect acceptance rate">{percent(auxiliary.incorrectAcceptanceRate)}</Fact>}
      {auxiliary.incorrectRejectionRate != null && <Fact name="Incorrect rejection rate">{percent(auxiliary.incorrectRejectionRate)}</Fact>}
    </dl>
    {decisions.length > 0 && <p className="muted">Constraint violations count eligibility scenarios that accepted a job expected to be rejected.</p>}
    {errors > 0 && passed + failed > 0 && <p className="muted">Pass rate uses scenarios with a recorded pass or fail.</p>}
    <div><h3>Failure categories</h3>
      {failureCategories.size > 0 ? <ul className="failure-categories">{[...failureCategories].map(([category, count]) =>
        <li key={category}>{scenarioCategory(category)} <strong>{count}</strong></li>)}</ul>
        : <p className="muted">No failures or execution errors were recorded.</p>}
    </div>
  </PageCard>
}

export function ExplanationGrounding({ cases, auxiliary }: { cases: EvaluationCase[]; auxiliary: EvaluationRun['auxiliary'] }) {
  let claims = 0, unsupported = 0, observations = 0, probes = 0, detected = 0
  for (const item of cases) {
    // Archived reports store measured evidence counts in the evaluator's outcome text.
    const outcome = typeof item.actual === 'string' && /^(?:ACCEPTED|REJECTED|NEEDS_VERIFICATION) claims (\d+) unsupported (\d+) tampered rejected (True|False|None)$/.exec(item.actual)
    if (!outcome || item.outcome === 'ERROR') continue
    const checked = Number(outcome[1])
    const missing = Number(outcome[2])
    if (!Number.isSafeInteger(checked) || !Number.isSafeInteger(missing) || missing > checked) continue
    claims += checked
    unsupported += missing
    observations++
    if (outcome[3] !== 'None') {
      probes++
      if (outcome[3] === 'True') detected++
    }
  }
  const checked = cases.filter(item => item.outcome === 'PASS' || item.outcome === 'FAIL')
  const errors = cases.filter(item => item.outcome === 'ERROR').length
  return <PageCard title="Explanation grounding" description="Evidence scenarios check the decision, its source references, reproducibility and response to tampering.">
    <dl className="fact-list statistics">
      {observations > 0 && <><Fact name="Evidence-backed claims">{claims - unsupported}</Fact><Fact name="Unsupported claims">{unsupported}</Fact></>}
      {checked.length > 0 && <Fact name="Evidence verification failures">{checked.filter(item => item.outcome === 'FAIL').length} of {checked.length}</Fact>}
      {probes > 0 && <Fact name="Tampering detected">{detected} of {probes}</Fact>}
      {auxiliary.evidenceReferenceAccuracy != null && <Fact name="Evidence check accuracy">{percent(auxiliary.evidenceReferenceAccuracy)}</Fact>}
      {errors > 0 && <Fact name="Execution errors">{errors}</Fact>}
    </dl>
    {observations > 0 && observations < cases.length && <p className="muted">Claim counts are available for {observations} of {cases.length} evidence scenarios.</p>}
  </PageCard>
}
