import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { MessageSquarePlus } from 'lucide-react'
import { useRef, useState } from 'react'
import type { FormEvent } from 'react'
import type { Api } from './api'
import { ApiError } from './api'
import { Empty, ErrorNotice, Heading, Loading, Notice, PageCard, Pager } from './components'
import type { FeedbackCategory, FeedbackInput, FeedbackScope } from './contracts'
import { feedbackCategories } from './contracts'
import { dateTime, words } from './format'

export function FeedbackForm({ api, runId, jobId }: { api: Api; runId: string; jobId: string }) {
  const client = useQueryClient()
  const preferences = useQuery({ queryKey: ['preferences'], queryFn: ({ signal }) => api.preferences(signal) })
  const [category, setCategory] = useState<FeedbackCategory>('NOT_INTERESTED')
  const [scope, setScope] = useState<FeedbackScope>('JOB')
  const [note, setNote] = useState('')
  const lastSubmission = useRef<{ payload: string; id: string } | null>(null)
  const submit = useMutation({
    mutationFn: (input: FeedbackInput) => api.sendFeedback(input),
    onSuccess: result => {
      setNote('')
      lastSubmission.current = null
      if (result.preferenceState) client.setQueryData(['preferences'], result.preferenceState)
      void client.invalidateQueries({ queryKey: ['feedback'] })
      void client.invalidateQueries({ queryKey: ['preferenceHistory'] })
    },
    onError: error => {
      if (error instanceof ApiError && error.status === 409) void client.invalidateQueries({ queryKey: ['preferences'] })
    },
  })
  function onSubmit(event: FormEvent) {
    event.preventDefault()
    if (submit.isPending || (scope === 'PREFERENCE' && (!note.trim() || !preferences.data))) return
    const data = { runId, jobId, category, scope, note: note.trim(), expectedPreferenceVersion: preferences.data?.version ?? null }
    const payload = JSON.stringify(data)
    const id = lastSubmission.current?.payload === payload ? lastSubmission.current.id : crypto.randomUUID()
    lastSubmission.current = { payload, id }
    submit.mutate({ ...data, idempotencyKey: id })
  }
  return <PageCard title="Recommendation feedback">
    <form className="form" onSubmit={onSubmit}>
      <label>Feedback category<select value={category} onChange={event => setCategory(event.target.value as FeedbackCategory)}>
        {feedbackCategories.map(item => <option value={item} key={item}>{words(item)}</option>)}
      </select></label>
      <label>Apply to<select value={scope} onChange={event => setScope(event.target.value as FeedbackScope)}>
        <option value="JOB">This opportunity only</option><option value="PREFERENCE">Future preferences</option>
      </select></label>
      <label>{scope === 'PREFERENCE' ? 'Describe the preference change' : 'Optional note'}
        <textarea rows={3} maxLength={500} required={scope === 'PREFERENCE'} value={note} onChange={event => setNote(event.target.value)} />
        <small>{scope === 'JOB' ? 'Not interested hides this job from future recommendations.' : 'Your note is interpreted as an explicit preference update.'}</small>
      </label>
      <ErrorNotice error={submit.error ?? (scope === 'PREFERENCE' && preferences.error)} />
      {submit.data && <Notice tone={submit.data.preferenceState?.clarifications.length ? 'warning' : 'success'}>
        {submit.data.preferenceState?.clarifications.length ? <>
          <strong>Feedback saved. Clarification needed.</strong><ul>{submit.data.preferenceState.clarifications.map(text => <li key={text}>{text}</li>)}</ul>
        </> : <>Feedback saved{submit.data.scope === 'PREFERENCE' && ' · preference version ' + submit.data.preferenceVersion}.</>}
      </Notice>}
      <button className="button primary" type="submit" disabled={submit.isPending || (scope === 'PREFERENCE' && !preferences.data)}>
        <MessageSquarePlus size={16} aria-hidden="true" />{submit.isPending ? 'Saving…' : 'Submit feedback'}
      </button>
    </form>
  </PageCard>
}

export function FeedbackHistory({ api, readOnly }: { api: Api; readOnly: boolean }) {
  const client = useQueryClient()
  const [page, setPage] = useState(0)
  const records = useQuery({ queryKey: ['feedback', page], queryFn: ({ signal }) => api.feedback(page, signal) })
  const withdraw = useMutation({
    mutationFn: api.withdrawFeedback, onSuccess: () => client.invalidateQueries({ queryKey: ['feedback'] }),
  })
  return <>
    <Heading title="Feedback history">Review the signals and explicit preference changes you sent after a recommendation.</Heading>
    <PageCard title="Your feedback" description="Correct persistent preference changes in the candidate workspace."
      actions={<a className="button secondary" href="#/candidate">View effective preferences</a>}>
      {records.isPending && <Loading />}
      <ErrorNotice error={records.error ?? withdraw.error} />
      {records.data && (records.data.items.length ? <ol className="timeline feedback-timeline">
        {records.data.items.map(item => <li key={item.id}>
          <div className="timeline-header"><strong>{words(item.category)}</strong><time dateTime={item.createdAt}>{dateTime(item.createdAt)}</time></div>
          <p>{item.scope === 'JOB' ? 'Job-specific feedback' : 'Explicit preference feedback'} · Preference v{item.preferenceVersion}
            {item.withdrawnAt && ' · Withdrawn'}</p>
          {item.note && <p className="feedback-note">{item.note}</p>}
          <div className="button-row">
            <a className="text-link" href={'#/decision?run=' + encodeURIComponent(item.runId) + '&job=' + encodeURIComponent(item.jobId)}>Open decision</a>
            {!readOnly && item.scope === 'JOB' && !item.withdrawnAt && <button className="button secondary small" type="button"
              onClick={() => withdraw.mutate(item.id)} disabled={withdraw.isPending}>Withdraw feedback</button>}
          </div>
        </li>)}
      </ol> : <Empty title="No feedback submitted"><a href="#/recommendations">Open a recommendation</a> to send feedback on it.</Empty>)}
      {records.data && <Pager {...records.data} onChange={setPage} />}
    </PageCard>
  </>
}
