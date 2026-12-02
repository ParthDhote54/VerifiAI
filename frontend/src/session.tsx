import { useMutation } from '@tanstack/react-query'
import { LockKeyhole, ShieldCheck } from 'lucide-react'
import { useState } from 'react'
import type { FormEvent } from 'react'
import type { Api } from './api'
import type { Identity } from './contracts'
import { ErrorNotice, Notice } from './components'

export function SignIn({ api, onSignIn, message, registration, allowRegistration }: {
  api: Api; onSignIn: (user: Identity) => void; message?: string; registration: boolean; allowRegistration: boolean
}) {
  const [name, setName] = useState('')
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [confirmation, setConfirmation] = useState('')
  const [visible, setVisible] = useState(false)
  const [validation, setValidation] = useState('')
  const mutation = useMutation({
    mutationFn: () => registration ? api.register(name.trim(), username.trim(), password) : api.login(username.trim(), password),
    onSuccess: user => { setPassword(''); setConfirmation(''); mutation.reset(); onSignIn(user) },
  })

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (mutation.isPending || !username.trim() || !password) return
    if (registration && (password !== confirmation || [...password].length < 12 || new TextEncoder().encode(password).length > 72)) {
      setValidation('Enter matching passwords with 12 or more characters and at most 72 UTF-8 bytes.'); return
    }
    setValidation('')
    mutation.mutate()
  }

  return <div className="auth-grid">
    <div className="auth-intro">
      <div className="section-icon"><ShieldCheck size={26} aria-hidden="true" /></div>
      <h1>{registration ? 'Create your candidate account' : 'Sign in to your workspace'}</h1>
      <p>Set your career preferences, review decisions, and inspect the evidence behind each result.</p>
      <a className="text-link" href="#/demo">Try Interactive Demo</a>
    </div>
    <form className="card form auth-form" onSubmit={submit}>
      <h2><LockKeyhole size={19} aria-hidden="true" /> {registration ? 'Candidate registration' : 'Candidate sign-in'}</h2>
      {message && <p role="status" className="muted">{message}</p>}
      {registration && <label>Display name<input autoComplete="name" required maxLength={100} value={name} onChange={event => setName(event.target.value)} /></label>}
      <label>Username<input autoComplete="username" autoCapitalize="none" spellCheck={false} required maxLength={80} value={username}
        pattern={registration ? '[A-Za-z0-9][A-Za-z0-9._\\-]{2,79}' : undefined} onChange={event => setUsername(event.target.value)} />
        {registration && <small>Use 3–80 letters, digits, dots, underscores or hyphens.</small>}</label>
      <label>Password<input type={visible ? 'text' : 'password'} autoComplete={registration ? 'new-password' : 'current-password'} required maxLength={72}
        value={password} onChange={event => setPassword(event.target.value)} /></label>
      {registration && <label>Confirm password<input type={visible ? 'text' : 'password'} autoComplete="new-password" required maxLength={72}
        value={confirmation} onChange={event => setConfirmation(event.target.value)} /></label>}
      <button className="button secondary small" type="button" aria-pressed={visible} onClick={() => setVisible(value => !value)}>{visible ? 'Hide password' : 'Show password'}</button>
      {validation && <Notice tone="error">{validation}</Notice>}
      <ErrorNotice error={mutation.error} />
      <button className="button primary" disabled={mutation.isPending} type="submit">{mutation.isPending ? 'Please wait…' : registration ? 'Sign up' : 'Sign in'}</button>
      {registration ? <a className="text-link" href="#/login">Already have an account? Sign in</a> :
        allowRegistration && <a className="text-link" href="#/signup">Create an account</a>}
    </form>
  </div>
}
