import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { FilePenLine, MessageSquareText, Plus, SlidersHorizontal } from 'lucide-react'
import { useState } from 'react'
import type { FormEvent } from 'react'
import { ApiError } from './api'
import type { Api } from './api'
import { Empty, ErrorNotice, Heading, Loading, Notice, PageCard, Pager, Tags } from './components'
import type { Identity, Onboarding, Operation, PreferencePreview, PreferenceState, Profile, ProfileInput, Rule, Strength } from './contracts'
import { dateTime, money, words } from './format'

const examples = [
  { label: 'Backend internship', message: 'I want backend or Forward Deployed Engineering internships at product companies or funded startups. I require a minimum stipend of ₹25,000 per month. I am a fresher. I prefer Bengaluru, but remote work is also acceptable. Avoid service-based companies unless they offer at least ₹50,000 per month.' },
  { label: 'Change preferred city', message: 'Now require Pune only.' },
  { label: 'Raise minimum stipend', message: 'I require a minimum stipend of ₹35,000 per month.' },
]
const strengthNames: Record<Strength, string> = {
  REQUIRED: 'Hard requirements', PREFERRED: 'Flexible preferences', EXCLUDED: 'Exclusions', CONDITIONAL: 'Conditional exceptions',
}
const strengths: Strength[] = ['REQUIRED', 'PREFERRED', 'EXCLUDED', 'CONDITIONAL']

export function CandidateWorkspace({ api, readOnly, identity, onIdentity }: { api: Api; readOnly: boolean; identity?: Identity; onIdentity?: (identity: Identity) => void }) {
  const profile = useQuery({ queryKey: ['profile'], queryFn: ({ signal }) => api.profile(signal) })
  const step = identity?.onboarding ?? 'COMPLETE'
  const advance = useMutation({
    mutationFn: ({ next, version }: { next: Onboarding; version?: number }) => api.advance(next, version),
    onSuccess: value => {
      onIdentity?.(value)
      if (value.onboarding === 'COMPLETE') window.location.hash = '#/recommendations'
    },
  })
  return <>
    <Heading title="Candidate workspace">Manage your profile and turn career goals into editable recommendation criteria.</Heading>
    {step !== 'COMPLETE' && <Notice>{step === 'PROFILE' ? 'Step 1 of 2 · Build your candidate profile' : 'Step 2 of 2 · Review your career preferences'}</Notice>}
    {profile.isPending && <Loading>Loading candidate profile…</Loading>}
    <ErrorNotice error={profile.error} />
    <ErrorNotice error={advance.error} />
    {profile.isSuccess && <div className="workspace-layout">
      <div className="stack">
        <PageCard title={profile.data ? 'Candidate profile' : 'Create a candidate profile'}
          description="Your experience and skill list are used in recommendation runs.">
          <ProfileForm key={profile.data?.version ?? 'new'} api={api} initial={profile.data} readOnly={readOnly}
            onboarding={step === 'PROFILE'} advancing={advance.isPending}
            onSaved={step === 'PROFILE' ? () => advance.mutate({ next: 'PREFERENCES' }) : undefined} />
        </PageCard>
        {step === 'COMPLETE' && profile.data && <PreferenceHistory api={api} />}
      </div>
      {step !== 'PROFILE' && (profile.data ? <PreferenceWorkspace api={api} readOnly={readOnly}
        onContinue={step === 'PREFERENCES' ? version => advance.mutate({ next: 'COMPLETE', version }) : undefined}
        advancing={advance.isPending} /> :
        <PageCard title="Career preferences"><Empty title="Create a profile to continue">Then describe your dealbreakers and review the extracted preferences.</Empty></PageCard>)}
    </div>}
  </>
}

function ProfileForm({ api, initial, readOnly, onboarding, advancing, onSaved }: {
  api: Api; initial: Profile | null; readOnly: boolean; onboarding: boolean; advancing: boolean; onSaved?: () => void
}) {
  const client = useQueryClient()
  const [name, setName] = useState(initial?.name ?? '')
  const [experience, setExperience] = useState(initial?.experienceYears?.toString() ?? '')
  const [skills, setSkills] = useState(initial?.skills.join(', ') ?? '')
  const [region, setRegion] = useState(initial?.region ?? '')
  const [workAuthorizations, setWorkAuthorizations] = useState(initial?.workAuthorizations?.join(', ') ?? '')
  const [headline, setHeadline] = useState(initial?.headline ?? '')
  const [education, setEducation] = useState(initial?.education ?? '')
  const [background, setBackground] = useState(initial?.background ?? '')
  const [validation, setValidation] = useState('')
  const save = useMutation({
    mutationFn: (input: ProfileInput) => initial ? api.updateProfile(initial.id, initial.version, input) : api.createProfile(input),
    onSuccess: value => { client.setQueryData(['profile'], value); onSaved?.() },
    onError: error => {
      if (error instanceof ApiError && error.status === 409) void client.invalidateQueries({ queryKey: ['profile'] })
    },
  })
  function submit(event: FormEvent) {
    event.preventDefault()
    if (readOnly || save.isPending || advancing) return
    const skillList = [...new Set(skills.split(/[,\n]/).map(skill => skill.trim()).filter(Boolean))]
    const authorizationList = [...new Set(workAuthorizations.split(/[ ,]+/).map(item => item.trim().toUpperCase()).filter(Boolean))]
    if (!name.trim() || skillList.length > 40 || skillList.some(skill => skill.length > 50)) {
      setValidation('Enter a name and up to 40 skills, each at most 50 characters.')
      return
    }
    if (onboarding && (experience === '' || !skillList.length)) {
      setValidation('Enter your years of experience and at least one skill. Use 0 if you are just starting out.'); return
    }
    if (authorizationList.length > 16 || authorizationList.some(item => !/^[A-Z]{2}$/.test(item))) {
      setValidation('Enter work authorizations as comma-separated two-letter country codes.')
      return
    }
    setValidation('')
    save.mutate({ name: name.trim(), experienceYears: experience === '' ? null : Number(experience), skills: skillList,
      region: region.trim().toUpperCase() || null, workAuthorizations: authorizationList.length ? authorizationList : null,
      headline: headline.trim() || null, education: education.trim() || null, background: background.trim() || null })
  }
  return <form className="form" onSubmit={submit}>
    <label>Display name<input required maxLength={100} value={name} onChange={event => setName(event.target.value)} placeholder="Demo Candidate" readOnly={readOnly} /></label>
    <label>Professional headline<input maxLength={140} value={headline} onChange={event => setHeadline(event.target.value)} placeholder="Backend engineering student" readOnly={readOnly} /></label>
    <div className="form-row">
      <label>Experience in years<input type="number" min="0" max="60" step="0.01" value={experience} onChange={event => setExperience(event.target.value)} placeholder="0" readOnly={readOnly} /></label>
      <label>Work region<input value={region} onChange={event => setRegion(event.target.value)} minLength={2} maxLength={2} pattern="[A-Za-z]{2}" placeholder="IN" readOnly={readOnly} /></label>
    </div>
    <label>Skills<textarea rows={2} maxLength={2100} value={skills} onChange={event => setSkills(event.target.value)} placeholder="Java, Spring Boot, SQL" readOnly={readOnly} />
      <small>Separate skills with commas.</small></label>
    <label>Work authorizations<input value={workAuthorizations} onChange={event => setWorkAuthorizations(event.target.value)} maxLength={100} placeholder="IN, SG" readOnly={readOnly} />
      <small>Optional, two-letter country codes.</small></label>
    <details><summary>Education and background</summary>
      <label>Education status<input maxLength={100} value={education} onChange={event => setEducation(event.target.value)} readOnly={readOnly} /></label>
      <label>Professional background<textarea rows={2} maxLength={1000} value={background} onChange={event => setBackground(event.target.value)} readOnly={readOnly} /></label>
    </details>
    {validation && <Notice tone="error">{validation}</Notice>}
    <ErrorNotice error={save.error} />
    {!readOnly && <button className="button primary" disabled={save.isPending || advancing} type="submit"><FilePenLine size={16} aria-hidden="true" />
      {save.isPending || advancing ? 'Saving…' : onboarding ? 'Save and continue' : initial ? 'Save profile' : 'Create profile'}</button>}
  </form>
}

function PreferenceWorkspace({ api, readOnly, onContinue, advancing }: {
  api: Api; readOnly: boolean; onContinue?: (version: number) => void; advancing: boolean
}) {
  const client = useQueryClient()
  const state = useQuery({ queryKey: ['preferences'], queryFn: ({ signal }) => api.preferences(signal) })
  const [message, setMessage] = useState('')
  const [saved, setSaved] = useState(false)
  const [preview, setPreview] = useState<PreferencePreview | null>(null)
  function applyState(value: PreferenceState) {
    client.setQueryData(['preferences'], value)
    void client.invalidateQueries({ queryKey: ['preferenceHistory'] })
    setSaved(value.clarifications.length === 0)
  }
  function refreshOnConflict(error: Error) {
    if (error instanceof ApiError && error.status === 409) void client.invalidateQueries({ queryKey: ['preferences'] })
  }
  const send = useMutation({
    mutationFn: ({ text, version }: { text: string; version: number }) => api.sendPreference(text, version),
    onSuccess: value => { applyState(value); if (!value.clarifications.length) setMessage('') },
    onError: refreshOnConflict,
  })
  const draft = useMutation({
    mutationFn: ({ text, version }: { text: string; version: number }) => api.previewPreference(text, version),
    onSuccess: setPreview, onError: refreshOnConflict,
  })
  const confirm = useMutation({
    mutationFn: api.confirmPreference,
    onSuccess: value => { applyState(value); setPreview(null); setMessage('') }, onError: refreshOnConflict,
  })
  const edit = useMutation({
    mutationFn: ({ operations, version }: { operations: Operation[]; version: number }) => api.changeRules(operations, version),
    onSuccess: applyState,
    onError: refreshOnConflict,
  })
  const pending = send.isPending || edit.isPending || draft.isPending || confirm.isPending || advancing
  function submitMessage(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const text = message.trim()
    if (!state.data || !text || readOnly || pending) return
    setSaved(false)
    setPreview(null)
    const input = { text, version: state.data.version }
    if (onContinue) draft.mutate(input)
    else send.mutate(input)
  }
  function changeRule(operations: Operation[]) {
    if (!state.data || readOnly || pending) return
    setSaved(false)
    setPreview(null)
    edit.mutate({ operations, version: state.data.version })
  }
  return <div className="stack preference-stack">
    <PageCard title="Career preferences" description="Describe the roles you want and the requirements that should shape your shortlist.">
      <form className="form" onSubmit={submitMessage}>
        <label>Describe your search<textarea value={message} required maxLength={3000} onChange={event => { setMessage(event.target.value); setPreview(null) }}
          placeholder="I want backend internships with a minimum monthly stipend of ₹25,000." rows={4} readOnly={readOnly} /></label>
        {!readOnly && <div className="example-chips">{examples.map(example =>
          <button type="button" className="chip" key={example.label} onClick={() => { setMessage(example.message); setPreview(null) }}>{example.label}</button>)}</div>}
        <ErrorNotice error={send.error ?? draft.error ?? confirm.error} />
        {!readOnly && <button type="submit" className="button primary" disabled={!state.data || !message.trim() || pending}>
          <MessageSquareText size={17} aria-hidden="true" />{send.isPending || draft.isPending ? 'Interpreting…' : onContinue ? 'Preview preferences' : 'Apply preference message'}
        </button>}
      </form>
    </PageCard>
    {preview && <PageCard title="Proposed preferences">
      {!!preview.state.clarifications.length && <Notice tone="warning"><strong>Clarification needed</strong>
        <ul>{preview.state.clarifications.map(item => <li key={item}>{item}</li>)}</ul></Notice>}
      {preview.draftId && <><RuleList rules={preview.state.rules} onChange={() => {}} locked readOnly />
        <button type="button" className="button primary" disabled={pending} onClick={() => confirm.mutate(preview.draftId!)}>Save proposed preferences</button></>}
    </PageCard>}
    <PageCard title="Effective preferences" description="Corrections are stored as a new preference version."
      actions={state.data && <span className="badge neutral">Version {state.data.version}</span>}>
      {state.isPending && <Loading />}
      <ErrorNotice error={state.error ?? edit.error} />
      {saved && <Notice tone="success">Preference state saved.</Notice>}
      {!!state.data?.clarifications.length && <Notice tone="warning"><strong>Clarification needed</strong>
        <ul>{state.data.clarifications.map(clarification => <li key={clarification}>{clarification}</li>)}</ul>
      </Notice>}
      {state.data && <RuleList rules={state.data.rules} onChange={changeRule} locked={readOnly || pending} readOnly={readOnly} />}
      {state.data && onContinue && !readOnly && <button className="button primary" type="button"
        disabled={pending || preview !== null || !!message.trim()} onClick={() => onContinue(state.data.version)}>
        {advancing ? 'Confirming…' : state.data.rules.length ? 'Confirm preferences and continue' : 'Continue without preferences'}</button>}
    </PageCard>
  </div>
}

function RuleList({ rules, onChange, locked, readOnly }: {
  rules: Rule[]; onChange: (operations: Operation[]) => void; locked: boolean; readOnly: boolean
}) {
  const [opened, setOpened] = useState<string | null>(null)
  return <div className="rule-list">
    {!rules.length && <Empty title="No preferences recorded">Enter a preference message or add a structured exclusion.</Empty>}
    {strengths.map(strength => {
      const group = rules.filter(rule => rule.strength === strength)
      if (!group.length) return null
      return <section key={strength} className="rule-group"><h3>{strengthNames[strength]}</h3>
        {group.map(rule => {
          const key = rule.field + rule.strength
          return <div className="rule" key={key}>
            <div className="rule-summary"><div><strong>{words(rule.field)}</strong>
              <p>{rule.values.map(words).join(', ')}{rule.compensation && (rule.values.length ? ' · minimum ' : 'Minimum ') + money(rule.compensation)}</p></div>
              {!readOnly && <button className="button secondary small" type="button" aria-expanded={opened === key}
                onClick={() => setOpened(opened === key ? null : key)}><SlidersHorizontal size={15} aria-hidden="true" /> Correct</button>}
            </div>
            {opened === key && <RuleCorrection initial={rule} locked={locked} onChange={onChange} />}
          </div>
        })}
      </section>
    })}
    {!readOnly && <button className="button secondary" type="button" aria-expanded={opened === 'add-company'}
      onClick={() => setOpened(opened === 'add-company' ? null : 'add-company')}><Plus size={16} aria-hidden="true" /> Exclude a company</button>}
    {opened === 'add-company' && <RuleCorrection locked={locked} onChange={onChange} />}
  </div>
}

function RuleCorrection({ initial, locked, onChange }: { initial?: Rule; locked: boolean; onChange: (operations: Operation[]) => void }) {
  const [values, setValues] = useState(initial?.values.join(', ') ?? '')
  const [amount, setAmount] = useState(initial?.compensation?.amount.toString() ?? '')
  const [period, setPeriod] = useState(initial?.compensation?.period ?? 'MONTHLY')
  const [kind, setKind] = useState(initial?.compensation?.kind ?? 'STIPEND')
  const hasCompensation = !!initial?.compensation
  const field = initial?.field ?? 'COMPANY'
  const [strength, setStrength] = useState<Strength>(initial?.strength ?? 'EXCLUDED')
  function submit(event: FormEvent) {
    event.preventDefault()
    if (locked) return
    const entries = values.split(',').map(value => value.trim()).filter(Boolean)
    if (field !== 'COMPENSATION' && (!entries.length || entries.length > 16 || entries.some(entry => entry.length > 80))) return
    const operation: Operation = { kind: initial && initial.strength === strength ? 'UPDATE' : 'ADD', evidence: 'Candidate confirmed a structured preference correction in the workspace.',
      rule: { field, strength, values: entries, compensation: hasCompensation
        ? { amount: Number(amount), currency: initial?.compensation?.currency ?? 'INR', period, kind } : null } }
    onChange(initial && initial.strength !== strength ? [
      { kind: 'REMOVE', rule: { ...initial, values: [], compensation: null }, evidence: 'Candidate changed the preference strength.' }, operation,
    ] : [operation])
  }
  return <form className="form correction-form" onSubmit={submit}>
    {initial && ['PREFERRED', 'REQUIRED'].includes(initial.strength) && <label>Strength<select value={strength} onChange={event => setStrength(event.target.value as Strength)}>
      <option value="PREFERRED">Flexible preference</option><option value="REQUIRED">Hard requirement</option></select></label>}
    {field !== 'COMPENSATION' && <label>{initial ? 'Preference values' : 'Company name'}
      <input maxLength={initial ? 1295 : 80} required value={values} onChange={event => setValues(event.target.value)} /></label>}
    {hasCompensation && <div className="form-row three">
      <label>Minimum amount<input type="number" min="0" step="0.01" required value={amount} onChange={event => setAmount(event.target.value)} /></label>
      <label>Period<select value={period} onChange={event => setPeriod(event.target.value)}><option value="MONTHLY">Monthly</option><option value="ANNUAL">Annual</option></select></label>
      <label>Kind<select value={kind} onChange={event => setKind(event.target.value)}><option value="STIPEND">Stipend</option><option value="SALARY">Salary</option><option value="CTC">CTC</option></select></label>
    </div>}
    <div className="button-row">
      <button className="button primary small" type="submit" disabled={locked}>{initial ? 'Save correction' : 'Save exclusion'}</button>
      {initial && <button className="button danger small" type="button" disabled={locked}
        onClick={() => onChange([{ kind: 'REMOVE', rule: { ...initial, values: [], compensation: null }, evidence: 'Candidate removed a preference in the workspace.' }])}>Remove preference</button>}
    </div>
  </form>
}

function PreferenceHistory({ api }: { api: Api }) {
  const [page, setPage] = useState(0)
  const history = useQuery({ queryKey: ['preferenceHistory', page], queryFn: ({ signal }) => api.preferenceHistory(page, signal) })
  return <PageCard title="Preference history">
    {history.isPending && <Loading />}
    <ErrorNotice error={history.error} />
    {history.data && (history.data.items.length ? <ol className="timeline">
      {history.data.items.map(event => <li key={event.version}>
        <div className="timeline-header"><strong>Version {event.version}</strong><time dateTime={event.createdAt}>{dateTime(event.createdAt)}</time></div>
        <Tags values={[...new Set(event.operations.map(operation => words(operation.kind) + ' ' + words(operation.rule?.field).toLowerCase()))]} />
        <details><summary>Review change context</summary><ul>{[...new Set(event.operations.map(operation => operation.evidence))].map(evidence => <li key={evidence}>{evidence}</li>)}</ul></details>
      </li>)}
    </ol> : <Empty title="No changes yet" />)}
    {history.data && <Pager {...history.data} onChange={setPage} />}
  </PageCard>
}
