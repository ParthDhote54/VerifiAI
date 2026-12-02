import { useQuery } from '@tanstack/react-query'
import { FileCheck2 } from 'lucide-react'
import type { Api } from './api'
import { ConstraintBadge, Empty, ErrorNotice, Fact, Heading, JobIcon, Loading, OutcomeBadge, PageCard, Tags } from './components'
import { FeedbackForm } from './feedback'
import { dateTime, money, percent, sourceHref, title, valueText, words } from './format'

export function DecisionInspector({ api, runId, jobId, readOnly }: { api: Api; runId: string; jobId: string; readOnly: boolean }) {
  const detail = useQuery({
    queryKey: ['decision', runId, jobId], enabled: !!(runId && jobId), queryFn: ({ signal }) => api.decision(runId, jobId, signal),
  })
  const result = detail.data
  const source = result?.job.details.source
  const url = source && !source.synthetic ? sourceHref(source.url) : undefined
  const facts = result?.job.details.facts
  return <>
    <Heading title="Decision inspector" actions={<a className="button secondary" href={'#/recommendations' + (runId ? '?run=' + encodeURIComponent(runId) : '')}>Back to recommendations</a>}>
      Trace a recommendation to the requirements and source information used in its run.
    </Heading>
    {(!runId || !jobId) && <PageCard title="Inspect a saved outcome">
      <Empty title="Choose an opportunity"><a href="#/recommendations">Open recommendations</a> and select Inspect decision on any job.</Empty>
    </PageCard>}
    {!!(runId && jobId) && detail.isPending && <Loading>Loading the stored decision…</Loading>}
    <ErrorNotice error={detail.error} />
    {result && facts && source && <>
      <PageCard title={result.job.details.originalTitle || title(facts.title)} description={title(facts.company)}
        actions={<OutcomeBadge outcome={result.decision.outcome} />} className="decision-overview">
        <dl className="fact-list statistics">
          <Fact name="Preference version">{result.preferenceVersion}</Fact>
          <Fact name="Preliminary score">{percent(result.ranking?.score)}</Fact>
          <Fact name="Final rank">{result.finalRank ?? 'Unavailable'}</Fact>
          <Fact name="Run time">{dateTime(result.createdAt)}</Fact>
        </dl>
      </PageCard>
      <div className="workspace-layout inspector-layout">
        <div className="stack">
          <PageCard title="Constraint results" description="Results are frozen at the time of the recommendation.">
            <div className="constraint-list">
              {result.decision.reasons.map((reason, index) => <article className="constraint" key={reason.code + '-' + index}>
                <div><strong>{words(reason.field)}</strong><p>{reason.recordedValue ?? 'Source value unavailable'}</p></div>
                <ConstraintBadge reason={reason} />
                <span className="constraint-code">{words(reason.code)}{reason.expectedValue && ' · Expected ' + reason.expectedValue}
                  {reason.mandatory === false ? ' · Flexible preference' : ''}</span>
              </article>)}
            </div>
          </PageCard>
          <PageCard title="Job snapshot">
            <div className="snapshot-title"><JobIcon company={facts.company} /><span>{title(facts.company)}</span></div>
            <dl className="fact-list snapshot-facts">
              <Fact name="Role">{words(facts.role)}</Fact><Fact name="Employment">{words(facts.employmentType)}</Fact>
              <Fact name="Location">{facts.location ? title(facts.location) : 'Undisclosed'}</Fact><Fact name="Work mode">{words(facts.workMode)}</Fact>
              <Fact name="Compensation">{money(facts.compensation)}</Fact>
              <Fact name="Minimum experience">{facts.minYears === null ? 'Undisclosed' : facts.minYears + ' years'}</Fact>
              <Fact name="Catalogue source">{source.synthetic ? 'Synthetic · ' : ''}{source.name}</Fact>
              <Fact name="Source record">{url ? <a href={url} target="_blank" rel="noopener noreferrer">{source.externalId}</a> : source.externalId}</Fact>
            </dl>
            {!!facts.skills?.length && <Tags values={facts.skills} />}
            {result.job.details.originalDescription && <details><summary>Original job description</summary><p className="source-description">{result.job.details.originalDescription}</p></details>}
            <details><summary>Version and retrieval context</summary><dl className="fact-list snapshot-facts">
              <Fact name="Job content version"><code className="long-code">{result.job.contentHash}</code></Fact>
              <Fact name="Validation rules">{result.context?.validationVersion ?? 'Unavailable'}</Fact>
              <Fact name="Explanation rules">{result.context?.explanationVersion ?? 'Unavailable'}</Fact>
              <Fact name="Candidate profile version">{result.context?.candidateProfileVersion ?? 'Unavailable'}</Fact>
              <Fact name="Embedding model">{result.context?.embeddingModel ?? 'Unavailable'}</Fact>
              <Fact name="Ranking profile">{result.context?.rankingProfile ?? 'Unavailable'}</Fact>
              <Fact name="Preference model">{result.context?.preferenceModel ?? 'Unavailable'}</Fact>
            </dl></details>
          </PageCard>
        </div>
        <div className="stack">
          <PageCard title="Explanation and evidence" description="Each claim links to facts stored with this job version.">
            {result.explanation ? <>
              <p className="explanation-summary"><FileCheck2 size={20} aria-hidden="true" />{result.explanation.summary}</p>
              {result.explanation.claims.map(claim => <article className="claim" key={claim.id}>
                <h3>{claim.text}</h3><p>{words(claim.type)} · {words(claim.jobField)}</p>
                {claim.evidence.map((evidence, index) => <dl className="fact-list evidence" key={evidence.sourceId + '-' + evidence.field + '-' + index}>
                  <Fact name="Verification">{words(evidence.verificationStatus)}</Fact>
                  <Fact name="Recorded evidence">{valueText(evidence.value)}</Fact>
                  <Fact name="Source reference">{evidence.source} · {evidence.sourceId}</Fact>
                  <Fact name="Source version"><code className="long-code">{evidence.sourceVersion}</code></Fact>
                </dl>)}
              </article>)}
            </> : <Empty title="Evidence details unavailable">Validation results and the job snapshot are available for this saved run.</Empty>}
          </PageCard>
          <PageCard title="Ranking breakdown">
            {result.ranking ? <dl className="fact-list ranking-facts">
              {result.preliminaryRank != null && <Fact name="Preliminary rank">{result.preliminaryRank}</Fact>}
              {Object.entries(result.ranking.components).map(([name, value]) =>
              <Fact name={words(name)} key={name}>{percent(value)}</Fact>)}</dl> : <Empty title="No preliminary ranking score recorded" />}
          </PageCard>
          {!readOnly && <FeedbackForm api={api} runId={runId} jobId={jobId} key={runId + jobId} />}
        </div>
      </div>
    </>}
  </>
}
