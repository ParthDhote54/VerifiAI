import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { BriefcaseBusiness, CalendarClock, CirclePlay, GitCompareArrows, MapPin, Search } from 'lucide-react'
import { useState } from 'react'
import type { Api } from './api'
import { Empty, ErrorNotice, Fact, Heading, JobIcon, Loading, Notice, OutcomeBadge, PageCard, Pager, StatusLabel, Tags } from './components'
import type { Outcome, Recommendation, RetrievalMode, Run } from './contracts'
import { constraintState, dateTime, milliseconds, money, outcomes, percent, title, words } from './format'

const tabs: Outcome[] = ['ACCEPTED', 'NEEDS_VERIFICATION', 'REJECTED']
const resultKeys = { ACCEPTED: 'accepted', NEEDS_VERIFICATION: 'needsVerification', REJECTED: 'rejected' } as const
const PAGE_SIZE = 8

export function decisionLink(runId: string, jobId: string) {
  return '#/decision?run=' + encodeURIComponent(runId) + '&job=' + encodeURIComponent(jobId)
}

export function Recommendations({ api, runId, readOnly }: { api: Api; runId: string; readOnly: boolean }) {
  const client = useQueryClient()
  const [mode, setMode] = useState<RetrievalMode>('HYBRID')
  const [historyPage, setHistoryPage] = useState(0)
  const runs = useQuery({ queryKey: ['runs', historyPage], queryFn: ({ signal }) => api.runs(historyPage, signal) })
  const selectedId = runId || (historyPage === 0 ? runs.data?.items[0]?.id : undefined) || ''
  const details = useQuery({
    queryKey: ['run', selectedId], enabled: !!selectedId, queryFn: ({ signal }) => api.run(selectedId, signal),
    refetchInterval: query => query.state.data?.status === 'RUNNING' ? 2000 : false,
  })
  const start = useMutation<Run, Error, string>({
    mutationFn: () => api.startRun(mode, 30),
    onSuccess: (data, origin) => {
      client.setQueryData(['run', data.id], data)
      void client.invalidateQueries({ queryKey: ['runs'] })
      setHistoryPage(0)
      if (window.location.hash === origin) window.location.hash = '#/recommendations?run=' + encodeURIComponent(data.id)
    },
  })
  return <>
    <Heading title="Recommendations">Inspect which opportunities meet your requirements and which facts still need verification.</Heading>
    <PageCard title="Recommendation runs" description="Each run preserves the job and preference versions used for its decisions."
      actions={!readOnly && <div className="run-actions">
        <label className="compact-label">Retrieval mode<select value={mode} onChange={event => setMode(event.target.value as RetrievalMode)}>
          <option value="HYBRID">Hybrid</option><option value="KEYWORD">Keyword</option><option value="SEMANTIC">Semantic</option>
          <option value="HYBRID_IMPROVED">Role-aware experiment</option>
        </select></label>
        <button className="button primary" type="button" disabled={start.isPending} onClick={() => start.mutate(window.location.hash)}>
          <CirclePlay size={18} aria-hidden="true" />{start.isPending ? 'Running…' : 'Run recommendations'}
        </button>
      </div>}>
      <ErrorNotice error={start.error ?? runs.error} />
      {start.isPending && <Loading>Retrieving and validating opportunities…</Loading>}
      {runs.isPending && <Loading>Loading run history…</Loading>}
      {runs.data && (runs.data.items.length > 0 ? <>
        <div className="run-list">{runs.data.items.map(item => <a key={item.id}
          className={'run-list-item ' + (selectedId === item.id ? 'selected' : '')} aria-current={selectedId === item.id ? 'true' : undefined}
          href={'#/recommendations?run=' + encodeURIComponent(item.id)}>
          <CalendarClock size={17} aria-hidden="true" /><strong>{dateTime(item.createdAt)}</strong><span>Preference v{item.preferenceVersion}</span><StatusLabel value={item.status} />
        </a>)}</div>
        <Pager {...runs.data} onChange={setHistoryPage} />
      </> : <Empty title="No recommendation runs">Set your <a href="#/candidate">candidate preferences</a> and start a recommendation run.</Empty>)}
    </PageCard>
    {selectedId && details.isPending && <Loading>Loading the saved recommendation run…</Loading>}
    <ErrorNotice error={details.error} />
    {details.data && <RecommendationResults key={details.data.id} run={details.data} />}
  </>
}

function RecommendationResults({ run }: { run: Run }) {
  const [tab, setTab] = useState<Outcome>('ACCEPTED')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(0)
  const results = run.result
  if (run.status === 'RUNNING') return <Loading>Waiting for recruitment decisions…</Loading>
  if (run.status === 'FAILED' || !results) return <Notice tone="error">This run could not finish. {run.errorCode && 'Reason code ' + run.errorCode + '.'}</Notice>
  const needle = search.trim().toLocaleLowerCase()
  const filtered = results[resultKeys[tab]].filter(recommendation => {
    const facts = recommendation.job.details.facts
    return [recommendation.job.details.originalTitle, facts.company, facts.location].some(value => value?.toLocaleLowerCase().includes(needle))
  })
  return <PageCard title="Run outcomes" description={'Preference v' + run.preferenceVersion + ' · ' + words(run.mode) + ' · ' + milliseconds(run.elapsedMs)}
    actions={<span className="badge neutral"><GitCompareArrows size={15} aria-hidden="true" />{results.embeddingModel}</span>}>
    <div className="results-toolbar">
      <div className="segments" aria-label="Decision outcomes">
        {tabs.map(type => <button key={type} className={'segment ' + (tab === type ? 'active' : '')} type="button" aria-pressed={tab === type}
          onClick={() => { setTab(type); setPage(0) }}>{outcomes[type]} <span>{results[resultKeys[type]].length}</span></button>)}
      </div>
      <label className="search-control"><Search size={16} aria-hidden="true" />
        <input value={search} onChange={event => { setSearch(event.target.value); setPage(0) }} aria-label="Filter by role, company or location" placeholder="Filter opportunities" />
      </label>
    </div>
    {filtered.length ? <div className="job-list">
      {filtered.slice(page * PAGE_SIZE, (page + 1) * PAGE_SIZE).map(recommendation =>
        <JobCard recommendation={recommendation} runId={run.id} key={recommendation.job.id} />)}
    </div> : <Empty title={needle ? 'No opportunities match your filter' : 'No opportunities in this group'} />}
    <Pager page={page} size={PAGE_SIZE} total={filtered.length} onChange={setPage} />
  </PageCard>
}

function JobCard({ recommendation, runId }: { recommendation: Recommendation; runId: string }) {
  const { job, decision, ranking } = recommendation
  const { facts, source, originalTitle } = job.details
  const issue = decision.reasons.find(reason => reason.mandatory !== false && (
    decision.outcome === 'REJECTED' ? constraintState(reason) === 'FAIL' : constraintState(reason) === 'UNKNOWN'))
  return <article className="job-row">
    <header className="job-row-header">
      <JobIcon company={facts.company} />
      <div className="job-heading"><h3>{originalTitle || title(facts.title)}</h3><p>{title(facts.company)}</p></div>
      <OutcomeBadge outcome={decision.outcome} />
    </header>
    <div className="job-meta">
      <span><MapPin size={15} aria-hidden="true" />{facts.location ? title(facts.location) : 'Location undisclosed'}{facts.workMode && ' · ' + words(facts.workMode)}</span>
      <span><BriefcaseBusiness size={15} aria-hidden="true" />{words(facts.employmentType)}</span>
      <strong>{money(facts.compensation)}</strong>
    </div>
    {!!facts.skills?.length && <Tags values={facts.skills.slice(0, 6)} />}
    {issue && <p className="job-reason">{decision.outcome === 'REJECTED' ? 'Required check failed' : 'Verify before applying'} · {words(issue.field)}</p>}
    <footer className="job-row-footer">
      <dl className="fact-list job-facts">
        <Fact name="Source">{source.synthetic ? 'Synthetic catalogue' : source.name}</Fact>
        {facts.postedAt && <Fact name="Posted">{dateTime(facts.postedAt)}</Fact>}
        {ranking && <Fact name="Rank score">{percent(ranking.score)}</Fact>}
      </dl>
      <a className="button secondary small" href={decisionLink(runId, job.id)}>Inspect decision</a>
    </footer>
  </article>
}
