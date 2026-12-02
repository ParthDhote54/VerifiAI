import type { ConstraintState, EvaluationConfiguration, Money, Outcome, Reason } from './contracts'

export const outcomes: Record<Outcome, string> = {
  ACCEPTED: 'Accepted',
  NEEDS_VERIFICATION: 'Needs verification',
  REJECTED: 'Rejected',
}
export const configurationNames: Record<EvaluationConfiguration, string> = {
  KEYWORD: 'Keyword',
  SEMANTIC: 'Semantic',
  HYBRID: 'Existing hybrid',
  HYBRID_IMPROVED: 'Role-aware experiment',
  VALIDATED: 'Validated pipeline',
}

export function words(value: string | null | undefined): string {
  if (!value) return 'Unknown'
  const terms = value.replaceAll('_', ' ').replace(/([a-z])([A-Z])/g, '$1 $2')
  return terms.charAt(0).toUpperCase() + terms.slice(1).toLowerCase()
}

export function title(value: string): string {
  return value ? value.charAt(0).toUpperCase() + value.slice(1) : value
}

export function dateTime(value: string | null | undefined) {
  if (!value) return 'Unavailable'
  return new Intl.DateTimeFormat('en-IN', { dateStyle: 'medium', timeStyle: 'short' }).format(new Date(value))
}

export function money(value: Money | null | undefined) {
  if (!value) return 'Not disclosed'
  const formatted = new Intl.NumberFormat('en-IN', { style: 'currency', currency: value.currency, maximumFractionDigits: 2 }).format(value.amount)
  return formatted + ' / ' + (value.period === 'MONTHLY' ? 'month' : value.period === 'ANNUAL' ? 'year' : value.period.toLowerCase())
}

export function percent(value: number | null | undefined) {
  return value == null ? 'Unavailable' : new Intl.NumberFormat('en-IN', { style: 'percent', maximumFractionDigits: 1 }).format(value)
}

export function milliseconds(value: number | null | undefined) {
  return value == null ? 'Unavailable' : new Intl.NumberFormat('en-IN', { maximumFractionDigits: 1 }).format(value) + ' ms'
}

export function valueText(value: unknown): string {
  if (value == null) return 'Not recorded'
  if (typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean') return String(value)
  if (Array.isArray(value)) return value.map(valueText).join(', ')
  return JSON.stringify(value)
}

export function sourceHref(input: string | null): string | undefined {
  if (!input) return undefined
  try {
    const url = new URL(input)
    if ((url.protocol === 'https:' || url.protocol === 'http:') && !url.username && !url.password) return url.href
  } catch { return undefined }
}

export function constraintState(reason: Reason): ConstraintState {
  return reason.state ?? (reason.match === 'YES' ? 'PASS' : reason.match === 'NO' ? 'FAIL' : 'UNKNOWN')
}
