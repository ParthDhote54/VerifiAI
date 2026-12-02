import { useState } from 'react'
import { Fact, Heading, Notice, OutcomeBadge, PageCard, Tags } from './components'
import { configurationNames, dateTime, money, percent, valueText, words } from './format'
import type { EvaluationConfiguration, Outcome, Rule } from './contracts'
import replay from './demo-replay.json'

export function DemoMetrics() {
  return <PageCard title="Verified synthetic evaluation" description={`${replay.benchmark.cohort} held-out personas at K=10. Recorded results from the audited BGE stack.`}>
    <div className="table-wrapper" tabIndex={0} role="region" aria-label="Held-out results table">
      <table className="metrics-table"><thead><tr><th scope="col">Configuration</th><th scope="col">P@10</th><th scope="col">R@10</th><th scope="col">NDCG@10</th></tr></thead>
        <tbody>{replay.benchmark.metrics.map(row => <tr key={row.configuration}>
          <th scope="row">{configurationNames[row.configuration as EvaluationConfiguration]}</th><td>{percent(row.precisionAtK)}</td>
          <td>{percent(row.recallAtK)}</td><td>{percent(row.ndcgAtK)}</td>
        </tr>)}</tbody></table>
    </div>
    <p>Hybrid recovered 40 relevant results across 140 slots. The labels allowed at most 41. One persona gained one result.</p>
    <details><summary>Evaluation provenance</summary><p>Source commit <code>{replay.benchmark.commit.slice(0, 7)}</code></p>
      <p className="long-code">Dataset digest <code>{replay.benchmark.digest}</code></p></details>
  </PageCard>
}

export function DemoReplay() {
  const [run, setRun] = useState<'before' | 'after'>('before')
  const active = replay[run]
  return <>
    <Heading title="Interactive demo">Explore how a Java and FDE internship shortlist changes when a candidate makes Pune mandatory.</Heading>
    <Notice>Recorded recommendation runs on synthetic data. The replay does not send messages to a model or write to a candidate account.</Notice>
    <div className="stack">
      <PageCard title="Synthetic candidate" description={`Preference extraction was ${replay.provider === 'DETERMINISTIC' ? 'deterministic' : 'model-assisted'}. Ranking used hybrid retrieval with ${active.embeddingModel}.`}>
        <Tags values={replay.profile.skills} />
        <p>{replay.before.message}</p>
        <div className="button-row" aria-label="Recorded preference scenarios">
          <button className="button secondary" type="button" aria-pressed={run === 'before'} onClick={() => setRun('before')}>View original run</button>
          <button className="button primary" type="button" aria-pressed={run === 'after'} onClick={() => setRun('after')}>Require Pune</button>
        </div>
      </PageCard>
      <PageCard title={run === 'before' ? 'Original decision snapshot' : 'Updated decision snapshot'}
        description={`Preference version ${active.preferenceVersion} · Recorded ${dateTime(active.recordedAt)}`}>
        {run === 'after' && <p>{active.message} The original decision snapshot remains available.</p>}
        <ul>{(active.rules as Rule[]).map(rule => <li key={`${rule.field}-${rule.strength}`}>
          <strong>{words(rule.strength)} {words(rule.field)}</strong> {rule.values.map(words).join(', ')} {rule.compensation && money(rule.compensation)}
        </li>)}</ul>
        <dl className="fact-list statistics" aria-live="polite"><Fact name="Accepted">{active.counts.accepted}</Fact>
          <Fact name="Needs verification">{active.counts.needsVerification}</Fact><Fact name="Rejected">{active.counts.rejected}</Fact></dl>
      </PageCard>
      <PageCard title="Inspect recorded decisions">
        <div className="case-list">{active.jobs.map(job => <details key={job.source} className="case">
          <summary>{job.title} <OutcomeBadge outcome={job.outcome as Outcome} /></summary>
          <p>{job.summary}</p>
          <ul>{job.claims.map(claim => <li key={claim.id}><p>{claim.text}</p>
            {claim.evidence.map(ref => <p key={ref.field} className="muted long-code">{words(ref.field)} · {words(ref.verificationStatus)} · {valueText(ref.value)}<br />
              {ref.sourceId} · <code>{ref.sourceVersion}</code></p>)}
          </li>)}</ul>
        </details>)}</div>
      </PageCard>
      <DemoMetrics />
    </div>
  </>
}

export function CaseStudy() {
  return <>
    <Heading title="Technical case study">Replay a recommendation using the preferences and evidence available when it was made.</Heading>
    <div className="stack">
      <PageCard title="What the replay verifies"><p>Spring records the candidate’s preference version, checks hard requirements and archives the exact source facts. FastAPI proposes changes and ranks the eligible pool. The decision inspector shows why a result passed, failed or needed verification.</p></PageCard>
      <PageCard title="A regression a reviewer can reproduce"><p>A prior parser treated the six in “six-month internship” as a ₹6 minimum stipend. The regression fixture requires ₹60,000. The same independent checks caught full-time roles being included after an explicit exclusion.</p></PageCard>
      <PageCard title="A path to integration"><p>An engineering team could replay approved, anonymized preferences and recommendation snapshots offline, review disagreements with a domain expert and add the confirmed failures to its release suite.</p><a className="button primary" href="#/demo">Try Interactive Demo</a></PageCard>
    </div>
  </>
}
