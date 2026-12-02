import { AudioLines, BookOpen, ChartNoAxesCombined, Check, ClipboardList, GitBranch, ListChecks, ScanLine, ShieldCheck } from 'lucide-react'
import { Heading, OutcomeBadge, PageCard } from './components'

const workflows = [
  { icon: AudioLines, title: 'Capture candidate intent', description: 'Describe roles, skills and dealbreakers. Review the structured preferences before using them in a run.', link: '#/candidate', action: 'Candidate workspace' },
  { icon: ShieldCheck, title: 'Inspect a decision', description: 'Check the saved job facts, validation rules and evidence that determined an outcome.', link: '#/decision', action: 'Decision inspector' },
  { icon: ChartNoAxesCombined, title: 'Evaluate ranking quality', description: 'Compare keyword, semantic and hybrid retrieval on labelled synthetic scenarios.', link: '#/measurements', action: 'Evaluation results' },
]

export function Overview({ signedIn, allowRegistration }: { signedIn: boolean; allowRegistration: boolean }) {
  return <>
    <Heading title="VerifiAI workspace">Independent engineering demonstration for candidate recommendation reliability.</Heading>
    <section className="hero">
      <div className="hero-copy">
        <p className="hero-label"><ScanLine size={17} aria-hidden="true" /> Recommendation reliability</p>
        <h2>See why a job made the shortlist.</h2>
        <p>Follow a candidate’s dealbreakers from the first message to a recommendation you can verify. The interactive demo uses recorded runs on synthetic data.</p>
        <div className="button-row"><a className="button primary hero-action" href="#/demo">Try Interactive Demo</a>
          <a className="button hero-secondary" href={signedIn ? '#/account' : '#/login'}>{signedIn ? 'Your account' : 'Sign In'}</a>
          {!signedIn && allowRegistration && <a className="button hero-secondary" href="#/signup">Sign Up</a>}</div>
      </div>
      <div className="hero-visual">
        <div className="hero-result">
          <div className="hero-result-header"><div className="hero-result-icon"><ClipboardList size={23} aria-hidden="true" /></div><div><small>Example decision</small><h3>Backend engineering intern</h3></div></div>
          <OutcomeBadge outcome="NEEDS_VERIFICATION" />
          <div className="hero-result-rule"><span>Required employment type</span><strong><Check size={14} aria-hidden="true" /> Internship</strong></div>
          <div className="hero-result-rule"><span>Monthly stipend</span><strong>Undisclosed</strong></div>
          <div className="hero-result-note">Confirm compensation to verify eligibility.</div>
        </div>
      </div>
    </section>
    <section className="workflow-section" aria-labelledby="workflow-title">
      <header className="section-heading"><h2 id="workflow-title">Explore the workflows</h2><div className="button-row"><a className="text-link" href="#/case-study">Technical case study</a><a className="text-link" href="#/guide"><BookOpen size={16} aria-hidden="true" /> Architecture and API</a></div></header>
      <div className="workflow-grid">
        {workflows.map(({ icon: Icon, title, description, link, action }) => <article className="card workflow-card" key={link}>
          <div className="section-icon"><Icon size={22} aria-hidden="true" /></div>
          <h3>{title}</h3><p>{description}</p><a href={link} className="text-link">{action}</a>
        </article>)}
      </div>
    </section>
  </>
}

export function Guide() {
  return <>
    <Heading title="Architecture and API">Follow a recommendation from the candidate message to a stored decision.</Heading>
    <div className="workflow-grid architecture-grid">
      <PageCard title="Candidate workspace"><div className="section-icon"><ListChecks size={21} /></div><p>React presents the current preference version, run history and evidence returned by the business service.</p></PageCard>
      <PageCard title="Business rules"><div className="section-icon"><ShieldCheck size={21} /></div><p>Spring Boot owns candidate state, catalogue provenance and the final eligibility decision. Candidate-scoped records stay behind its API.</p></PageCard>
      <PageCard title="Retrieval and evaluation"><div className="section-icon"><GitBranch size={21} /></div><p>FastAPI handles preference extraction, full-text and vector retrieval, and ranking comparisons. PostgreSQL stores the datasets and run records.</p></PageCard>
    </div>
    <PageCard title="API documentation" description="Inspect the service contract and response types in OpenAPI.">
      <a className="button secondary" href="/swagger-ui/index.html" target="_blank" rel="noopener noreferrer">Open Swagger UI</a>
    </PageCard>
  </>
}
