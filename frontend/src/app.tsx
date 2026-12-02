import { QueryClient, QueryClientProvider, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Activity, BookOpen, BriefcaseBusiness, ChartNoAxesCombined, CircleUserRound, LayoutGrid, LogOut, MessageCircle, ScanLine, ShieldCheck } from 'lucide-react'
import { useCallback, useEffect, useMemo, useState, useSyncExternalStore } from 'react'
import type { ReactNode } from 'react'
import { createApi } from './api'
import { CandidateWorkspace } from './candidate'
import { ErrorNotice, Heading, Loading, Notice, PageCard } from './components'
import { EvaluationDashboard, EvaluationOverview } from './evaluation'
import { FeedbackHistory } from './feedback'
import { DecisionInspector } from './inspector'
import { Guide, Overview } from './overview'
import { Recommendations } from './recommendations'
import { SignIn } from './session'
import type { Identity } from './contracts'
import { CaseStudy, DemoMetrics, DemoReplay } from './demo-replay'

const primary = [
  { path: 'overview', label: 'Overview', icon: LayoutGrid },
  { path: 'candidate', label: 'Candidate workspace', icon: CircleUserRound },
  { path: 'recommendations', label: 'Recommendations', icon: BriefcaseBusiness },
  { path: 'decision', label: 'Decision inspector', icon: ScanLine },
  { path: 'feedback', label: 'Feedback history', icon: MessageCircle },
] as const
const secondary = [
  { path: 'evaluation', label: 'Evaluation dashboard', icon: ChartNoAxesCombined },
  { path: 'guide', label: 'Architecture and API', icon: BookOpen },
  { path: 'account', label: 'Account settings', icon: CircleUserRound },
] as const
const navItems = [...primary, ...secondary]
const titles: Record<string, string> = { demo: 'Interactive demo', measurements: 'Evaluation results', 'case-study': 'Technical case study', login: 'Sign in', signup: 'Sign up' }
const publicApi = createApi()

function subscribe(callback: () => void) {
  window.addEventListener('hashchange', callback)
  return () => window.removeEventListener('hashchange', callback)
}
function currentHash() { return window.location.hash }

function WorkspaceScope({ children }: { children: ReactNode }) {
  const [cache] = useState(() => new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: 5000 } } }))
  return <QueryClientProvider client={cache}>{children}</QueryClientProvider>
}

export function App() {
  const queryClient = useQueryClient()
  const hash = useSyncExternalStore(subscribe, currentHash)
  const [path = '', parameters] = hash.replace(/^#\//, '').split('?', 2)
  const route = navItems.find(item => item.path === path) ?? (titles[path] ? { path, label: titles[path] } : primary[0])
  const query = new URLSearchParams(parameters)
  const runId = query.get('run') ?? ''
  const jobId = query.get('job') ?? ''
  const [sessionMessage, setSessionMessage] = useState('')
  const identity = useQuery({ queryKey: ['identity'], queryFn: ({ signal }) => publicApi.identity(signal), retry: false, staleTime: 30_000 })
  const session = identity.data
  const about = useQuery({ queryKey: ['about'], queryFn: ({ signal }) => publicApi.about(signal), staleTime: 30_000 })
  const readOnly = about.data?.readOnly ?? true
  const clearSession = useCallback((message: string) => {
    void queryClient.cancelQueries({ queryKey: ['identity'] })
    queryClient.setQueryData(['identity'], null)
    setSessionMessage(message)
  }, [queryClient])
  const api = useMemo(() => createApi(() => clearSession('Your session could not be authorized. Sign in again.')), [clearSession])
  const logout = useMutation({ mutationFn: api.logout, onSuccess: () => clearSession('You signed out of the workspace.') })

  function setIdentity(value: Identity) { queryClient.setQueryData(['identity'], value) }
  function signedIn(value: Identity) {
    setIdentity(value)
    setSessionMessage('')
    if (value.role === 'ADMIN') window.location.hash = '#/evaluation'
    else if (value.onboarding !== 'COMPLETE' || ['login', 'signup'].includes(route.path)) window.location.hash = '#/candidate'
  }

  useEffect(() => {
    if (!session?.expiresAt) return
    const timeout = window.setTimeout(() => clearSession('Your session expired. Sign in again.'),
      Math.max(0, Date.parse(session.expiresAt) - Date.now()))
    return () => window.clearTimeout(timeout)
  }, [session, clearSession])
  useEffect(() => { if (window.scrollY > 0) window.scrollTo(0, 0) }, [route.path])

  function nav(items: readonly (typeof navItems)[number][]) {
    return items.map(({ icon: Icon, path, label }) => <a key={path} href={'#/' + path}
      className={'nav-link ' + (route.path === path ? 'active' : '')} aria-current={route.path === path ? 'page' : undefined}>
      <Icon size={18} strokeWidth={1.8} aria-hidden="true" /><span>{label}</span>
    </a>)
  }

  const provider = about.data?.preferenceMode
  const mode = provider === 'DETERMINISTIC' ? 'Deterministic mode' : provider === 'LIVE_AI' ? 'Live AI mode' : 'AI service unavailable'
  const embedding = about.data?.embeddingMode === 'local' ? ' · BGE' : about.data?.embeddingMode === 'demo' ? ' · Token vectors' : ''
  const sessionControls = session ?
    <button className="button secondary small sign-out" type="button" disabled={logout.isPending} onClick={() => logout.mutate()}><LogOut size={16} /><span>Sign out</span></button>
    : <a className="button secondary small" href="#/login">Sign in</a>
  return <div className="shell">
    <a href="#main-content" className="skip-link" onClick={event => { event.preventDefault(); document.getElementById('main-content')?.focus() }}>Skip to content</a>
    <aside className="sidebar">
      <a className="brand" href="#/overview"><span className="brand-symbol"><ShieldCheck size={23} strokeWidth={2} aria-hidden="true" /></span>
        <span>VerifiAI<small>Independent demo</small></span></a>
      <nav className="navigation" aria-label="Main navigation">
        <div className="nav-group"><span className="nav-label">Workspace</span>{nav(session?.role === 'ADMIN' ? primary.slice(0, 1) : primary)}</div>
        <div className="nav-group"><span className="nav-label">Engineering</span>{nav(secondary)}</div>
      </nav>
      <div className="sidebar-footer">
        <div className="sidebar-foot-icon"><Activity size={18} aria-hidden="true" /></div>
        <div><strong>Synthetic catalogue</strong><span>Recommendation test data</span></div>
      </div>
    </aside>
    <div className="body-layout">
      <header className="topbar">
        <div className="breadcrumbs"><span>Workspace</span><span aria-hidden="true">/</span><strong>{route.label}</strong></div>
        <div className="topbar-actions">
          <span className="badge mode" title={about.data?.embeddingModel}>{mode}{embedding}</span>
          {session && <span className="account"><CircleUserRound size={18} aria-hidden="true" />{session.username}</span>}
          {sessionControls}
        </div>
      </header>
      <main className="content" id="main-content" tabIndex={-1}>
        {about.data?.readOnly && <Notice>Read-only demonstration. Saved decisions and evaluation runs can be viewed.</Notice>}
        <ErrorNotice error={logout.error} />
        {route.path === 'overview' ? <><Overview signedIn={!!session} allowRegistration={!about.data?.readOnly} />{session &&
          <WorkspaceScope key={session.id + session.expiresAt}><EvaluationOverview api={api} /></WorkspaceScope>}</>
          : route.path === 'guide' ? <Guide />
          : route.path === 'demo' ? <DemoReplay />
          : route.path === 'case-study' ? <CaseStudy />
          : route.path === 'measurements' ? <><Heading title="Evaluation results">Compare verified results on a frozen synthetic catalogue.</Heading><DemoMetrics /></>
          : identity.isPending ? <Loading>Checking your session…</Loading>
          : !session ? <><ErrorNotice error={identity.error} /><SignIn key={route.path} api={api} onSignIn={signedIn} message={sessionMessage}
              registration={route.path === 'signup' && !about.data?.readOnly} allowRegistration={!about.data?.readOnly} /></>
          : <WorkspaceScope key={session.id + session.expiresAt}>{route.path === 'account' ?
            <><Heading title="Account settings">Your signed-in identity and workspace role.</Heading><PageCard title={session.displayName}>
              <p>{session.username} · {session.role === 'ADMIN' ? 'Administrator' : 'Candidate'}</p>
              {session.role === 'CANDIDATE' && <a href="#/candidate" className="text-link">Edit candidate profile</a>}
            </PageCard></>
          : session.role === 'ADMIN' ? <EvaluationDashboard api={api} />
          : route.path === 'candidate' || session.onboarding !== 'COMPLETE' || ['login', 'signup'].includes(route.path) ?
            <CandidateWorkspace api={api} readOnly={readOnly} identity={session} onIdentity={setIdentity} />
          : route.path === 'recommendations' ? <Recommendations api={api} runId={runId} readOnly={readOnly} />
          : route.path === 'decision' ? <DecisionInspector api={api} runId={runId} jobId={jobId} readOnly={readOnly} />
          : route.path === 'feedback' ? <FeedbackHistory api={api} readOnly={readOnly} />
          : <EvaluationDashboard api={api} />}</WorkspaceScope>}
        <footer className="app-footer"><span>VerifiAI · Independent engineering demonstration</span>
          <a href="#/guide">Architecture and API</a></footer>
      </main>
    </div>
  </div>
}
