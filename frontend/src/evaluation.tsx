import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import type { Api } from './api'
import { Empty, ErrorNotice, Fact, Heading, Loading, Notice, PageCard, Pager, StatusLabel } from './components'
import type { EvaluationRun } from './contracts'
import { configurationNames, dateTime, percent, valueText, words } from './format'
import { BusinessValidation, ExplanationGrounding, hasRetrievalResults, RetrievalQuality, scenarioCategory } from './evaluation-results'

const DETAIL_PAGE_SIZE = 12

function evaluationName(run: EvaluationRun) {
  switch (run.split) {
    case 'critical': return 'Critical Business Rule Validation'
    case 'all': return 'Combined Evaluation'
    case 'development':
    case 'calibration':
    case 'held-out': return 'Recommendation Quality Benchmark'
    default: return hasRetrievalResults(run) ? 'Recommendation Quality Benchmark' : 'Saved Evaluation'
  }
}

function latestSuccessfulRetrieval(runs: EvaluationRun[] | undefined) {
  return runs?.filter(run => run.status === 'SUCCEEDED' && hasRetrievalResults(run))
    .reduce<EvaluationRun | undefined>((latest, run) =>
      !latest || Date.parse(run.completedAt ?? run.startedAt) > Date.parse(latest.completedAt ?? latest.startedAt) ? run : latest, undefined)
}

export function EvaluationOverview({ api }: { api: Api }) {
  const runs = useQuery({ queryKey: ['evaluations'], queryFn: ({ signal }) => api.evaluationRuns(signal) })
  const run = latestSuccessfulRetrieval(runs.data?.items)
  const keyword = run?.metrics.find(metric => metric.configuration === 'KEYWORD')
  const hybrid = run?.metrics.find(metric => metric.configuration === 'VALIDATED')
    ?? run?.metrics.find(metric => metric.configuration === 'HYBRID')
  if (!run || keyword?.precisionAtK == null || hybrid?.precisionAtK == null) return null
  return <PageCard title="Measured on synthetic data" className="overview-metrics" actions={<a className="text-link" href="#/evaluation">Open evaluation dashboard</a>}>
    <dl className="fact-list statistics">
      <Fact name={'Keyword precision @' + run.k}>{percent(keyword.precisionAtK)}</Fact>
      <Fact name={configurationNames[hybrid.configuration] + ' precision @' + run.k}>{percent(hybrid.precisionAtK)}</Fact>
      <Fact name="Evaluation split">{words(run.split)}</Fact>
      <Fact name="Labelled scenarios">{run.scenarioCount}</Fact>
    </dl>
  </PageCard>
}

export function EvaluationDashboard({ api }: { api: Api }) {
  const [selection, setSelection] = useState('')
  const runs = useQuery({ queryKey: ['evaluations'], queryFn: ({ signal }) => api.evaluationRuns(signal) })
  const items = runs.data?.items
  const selected = items?.find(run => run.id === selection) ?? latestSuccessfulRetrieval(items) ?? items?.[0]
  const runId = selected?.id ?? ''
  const detail = useQuery({ queryKey: ['evaluationDetail', runId], enabled: !!runId, queryFn: ({ signal }) => api.evaluationRun(runId, signal) })
  const run = detail.data ?? selected
  const validationCases = run?.cases?.filter(item => item.category !== 'RANKING') ?? []
  const evidenceCases = validationCases.filter(item => item.category === 'EVIDENCE')
  const showsValidation = validationCases.length > evidenceCases.length || (run?.split === 'critical' && evidenceCases.length > 0)
  const showsRetrieval = run != null && hasRetrievalResults(run)
  return <>
    <Heading title="Evaluation dashboard">Review recommendation quality, business rules and the evidence behind decisions.</Heading>
    <Notice>Independent engineering demonstration. All saved evaluations use synthetic jobs and candidate scenarios.</Notice>
    <PageCard title="Evaluation history"
      actions={selected && <label className="compact-label run-select">Evaluation run
        <select value={runId} onChange={event => setSelection(event.target.value)}>{items?.map(item =>
          <option key={item.id} value={item.id}>{evaluationName(item)}{item.split !== 'all' && item.split !== 'critical' && ' · ' + words(item.split)} · {dateTime(item.startedAt)}</option>)}
        </select>
      </label>}>
      {runs.isPending && <Loading>Loading evaluation history…</Loading>}
      <ErrorNotice error={runs.error} />
      {runs.isSuccess && !runs.data.items.length && <Empty title="No saved evaluations">
        Run the evaluation script from the project setup instructions to populate these measurements.
      </Empty>}
      {run && <>
        <dl className="fact-list statistics">
          <Fact name="Run status"><StatusLabel value={run.status} /></Fact>
          <Fact name="Scenarios">{run.scenarioCount}</Fact>
          <Fact name="Evaluation split">{words(run.split)}</Fact>
          <Fact name="Completed">{dateTime(run.completedAt)}</Fact>
        </dl>
        <details key={runId} className="run-configuration"><summary>Run configuration</summary><dl className="fact-list snapshot-facts">
          <Fact name="Dataset version"><code className="long-code">{run.datasetVersion}</code></Fact>
          <Fact name="Dataset digest"><code className="long-code">{run.datasetDigest}</code></Fact>
          <Fact name="Run ID"><code className="long-code">{run.id}</code></Fact>
          <Fact name="Code version"><code className="long-code">{run.codeVersion}</code></Fact>
          <Fact name="Metric version">{run.metricVersion}</Fact>
          <Fact name="Started">{dateTime(run.startedAt)}</Fact>
          {run.embeddingModel && run.embeddingModel !== 'not-measured' && <Fact name="Embedding model"><code className="long-code">{run.embeddingModel}</code></Fact>}
        </dl></details>
      </>}
    </PageCard>
    <ErrorNotice error={detail.error} />
    {run && <>
      {showsRetrieval && <RetrievalQuality metrics={run.metrics} k={run.k} />}
      {detail.isPending && <Loading>Loading recorded scenarios…</Loading>}
      {showsValidation && <BusinessValidation cases={validationCases} auxiliary={run.auxiliary} />}
      {evidenceCases.length > 0 && <ExplanationGrounding cases={evidenceCases} auxiliary={run.auxiliary} />}
      {detail.isSuccess && !showsRetrieval && !showsValidation && !evidenceCases.length && <Notice>No summary measurements were recorded. See the individual scenario results below.</Notice>}
      <EvaluationIssues key={runId} run={run} />
    </>}
  </>
}

function EvaluationIssues({ run }: { run: EvaluationRun }) {
  const [page, setPage] = useState(0)
  const [tab, setTab] = useState<'failures' | 'regressions' | 'cases'>('failures')
  const issues = tab === 'failures' ? run.failures : tab === 'regressions' ? run.regressions : []
  const cases = tab === 'cases' ? run.cases ?? [] : []
  const total = tab === 'cases' ? cases.length : issues.length
  return <PageCard title="Scenario findings">
    <div className="segments findings-tabs" aria-label="Evaluation findings">
      {(['failures', 'regressions', 'cases'] as const).map(value => <button key={value} type="button" disabled={value === 'cases' && !run.cases}
        className={'segment ' + (tab === value ? 'active' : '')} aria-pressed={tab === value}
        onClick={() => { setTab(value); setPage(0) }}>{value === 'cases' ? 'Scenario results' : words(value)}{value !== 'cases' && <span>{run[value].length}</span>}</button>)}
    </div>
    {total === 0 ? <Empty title={tab === 'cases' ? 'No scenario results recorded' : 'No ' + tab + ' recorded'} /> : <div className="case-list">
      {issues.slice(page * DETAIL_PAGE_SIZE, (page + 1) * DETAIL_PAGE_SIZE).map((issue, index) => <article className="case" key={issue.id + '-' + index}>
        <h3>{issue.id}</h3><p>{scenarioCategory(issue.category)}{issue.configuration && ' · ' + configurationNames[issue.configuration]}</p><p>{issue.message}</p>
      </article>)}
      {cases.slice(page * DETAIL_PAGE_SIZE, (page + 1) * DETAIL_PAGE_SIZE).map((comparison, index) => <details className="case" key={comparison.id + '-' + index}>
        <summary>{comparison.id} · {scenarioCategory(comparison.category)}{comparison.configuration && ' · ' + configurationNames[comparison.configuration]} · {words(comparison.outcome)}</summary>
        <dl className="fact-list snapshot-facts"><Fact name="Expected">{valueText(comparison.expected)}</Fact>
          <Fact name="Actual">{valueText(comparison.actual)}</Fact></dl>
      </details>)}
    </div>}
    <Pager page={page} size={DETAIL_PAGE_SIZE} total={total} onChange={setPage} />
  </PageCard>
}
