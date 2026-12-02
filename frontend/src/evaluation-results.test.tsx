import { render, screen, within } from '@testing-library/react'
import { expect, test } from 'vitest'
import type { EvaluationMetric } from './contracts'
import { ExplanationGrounding, RetrievalQuality } from './evaluation-results'

test('ranking hides unmeasured columns and distinguishes missing values from measured zeroes', () => {
  const keyword: EvaluationMetric = {
    configuration: 'KEYWORD', precisionAtK: null, recallAtK: null, ndcgAtK: 0.94, relevantCoverage: null, mrr: null,
    hardViolationRate: 0, unsupportedClaimRate: null, medianLatencyMs: null, p95LatencyMs: null,
    medianRetrievalMs: null, p95RetrievalMs: null, errorRate: 0,
  }
  render(<RetrievalQuality k={10} metrics={[keyword, { ...keyword, configuration: 'HYBRID', relevantCoverage: 1 }]} />)
  expect(screen.getByRole('columnheader', { name: 'NDCG@10' })).toBeVisible()
  expect(screen.queryByRole('columnheader', { name: 'Median retrieval' })).not.toBeInTheDocument()
  expect(screen.queryByRole('region', { name: /chart/i })).not.toBeInTheDocument()
  const row = within(screen.getByRole('row', { name: /^Keyword/ }))
  expect(row.getByRole('cell', { name: 'Not recorded' })).toBeVisible()
  expect(row.getAllByRole('cell', { name: '0%' })).toHaveLength(2)
})

test('an evidence execution error does not invent claim or tampering counts', () => {
  render(<ExplanationGrounding cases={[{
    id: 'evidence-timeout', category: 'EVIDENCE', outcome: 'ERROR', expected: 'Verified evidence', actual: 'AI_TIMEOUT',
  }]} auxiliary={{ evidenceReferenceAccuracy: null }} />)
  expect(screen.getByText('Execution errors')).toBeVisible()
  expect(screen.queryByText('Evidence-backed claims')).not.toBeInTheDocument()
  expect(screen.queryByText('Evidence verification failures')).not.toBeInTheDocument()
  expect(screen.queryByText('Tampering detected')).not.toBeInTheDocument()
})
