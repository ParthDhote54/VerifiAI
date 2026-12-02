import { AlertTriangle, Check, CircleHelp, Minus, X } from 'lucide-react'
import type { ReactNode } from 'react'
import { ApiError } from './api'
import type { ConstraintState, Outcome, Page, Reason } from './contracts'
import { constraintState, outcomes, words } from './format'

export function Heading({ title, children, actions }: { title: string; children?: ReactNode; actions?: ReactNode }) {
  return <header className="page-heading"><div><h1>{title}</h1>{children && <div className="lede">{children}</div>}</div>{actions}</header>
}

export function PageCard({ title, description, actions, children, className = '' }: {
  title: string; description?: string; actions?: ReactNode; children: ReactNode; className?: string
}) {
  return <section className={'card ' + className}>
    <header className="card-heading"><div><h2>{title}</h2>{description && <p>{description}</p>}</div>{actions}</header>
    {children}
  </section>
}

export function Notice({ children, tone = 'neutral' }: { children: ReactNode; tone?: 'neutral' | 'warning' | 'success' | 'error' }) {
  const Icon = tone === 'success' ? Check : tone === 'neutral' ? CircleHelp : AlertTriangle
  return <div className={'notice ' + tone} role={tone === 'error' ? 'alert' : 'status'}><Icon size={18} aria-hidden="true" /><div>{children}</div></div>
}

export function ErrorNotice({ error }: { error: unknown }) {
  if (!error) return null
  return <Notice tone="error">
    {error instanceof Error ? error.message : 'Something went wrong. Please try again.'}
    {error instanceof ApiError && error.correlationId && <small className="request-id">Request ID {error.correlationId}</small>}
  </Notice>
}

export function Loading({ children = 'Loading…' }: { children?: ReactNode }) {
  return <div className="loading" role="status"><span aria-hidden="true" />{children}</div>
}

export function Empty({ title, children }: { title: string; children?: ReactNode }) {
  return <div className="empty"><CircleHelp size={24} aria-hidden="true" /><h3>{title}</h3>{children && <div>{children}</div>}</div>
}

export function OutcomeBadge({ outcome }: { outcome: Outcome }) {
  const Icon = outcome === 'ACCEPTED' ? Check : outcome === 'REJECTED' ? X : CircleHelp
  return <span className={'badge ' + outcome.toLowerCase()}><Icon size={14} aria-hidden="true" />{outcomes[outcome]}</span>
}

const constraintLabel: Record<ConstraintState, string> = { PASS: 'Pass', FAIL: 'Fail', UNKNOWN: 'Unknown', NOT_APPLICABLE: 'Not applicable' }

export function ConstraintBadge({ reason }: { reason: Reason }) {
  const state = constraintState(reason)
  const Icon = state === 'PASS' ? Check : state === 'FAIL' ? X : state === 'UNKNOWN' ? CircleHelp : Minus
  return <span className={'badge constraint-' + state.toLowerCase()}><Icon size={13} aria-hidden="true" />{constraintLabel[state]}</span>
}

export function Pager({ page, size, total, onChange }: Pick<Page<unknown>, 'page' | 'size' | 'total'> & { onChange: (page: number) => void }) {
  if (total <= size) return null
  return <nav className="pager" aria-label="Pagination">
    <span>{page * size + 1}–{Math.min(page * size + size, total)} of {total}</span>
    <div className="button-row">
      <button className="button secondary" disabled={page === 0} onClick={() => onChange(page - 1)}>Previous</button>
      <button className="button secondary" disabled={(page + 1) * size >= total} onClick={() => onChange(page + 1)}>Next</button>
    </div>
  </nav>
}

export function Tags({ values }: { values: string[] }) {
  return <div className="tags">{values.map(value => <span key={value} className="tag">{value}</span>)}</div>
}

export function JobIcon({ company }: { company: string }) {
  return <span className="job-icon" aria-hidden="true">{company.split(/\s+/).slice(0, 2).map(part => part.charAt(0).toUpperCase()).join('') || 'VI'}</span>
}

export function Fact({ name, children }: { name: string; children: ReactNode }) {
  return <div className="fact"><dt>{name}</dt><dd>{children}</dd></div>
}

export function StatusLabel({ value }: { value: string }) {
  return <span className={'badge ' + (value === 'SUCCEEDED' ? 'accepted' : value === 'FAILED' ? 'rejected' : 'neutral')}>{words(value)}</span>
}
