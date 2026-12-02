# Evidence-grounded explanations

`deterministic-evidence-v1` produces a concise decision summary and versioned claims in Spring. Each claim has an ID, type, text, a job field and related preference field when applicable, and source references. A reference includes its structured value, canonical job ID, source, source record ID, and the job content hash and update timestamp. The evidence status distinguishes `VERIFIED` snapshot fields, `FIELD_MISSING`, and `FIELD_DISPUTED`. Verified means the record supports the reference. Independent employer verification is a separate activity.

```mermaid
sequenceDiagram
    participant Spring
    participant Ranker as FastAPI ranker
    participant Archive as Business schema
    participant Candidate
    Spring->>Archive: Store frozen inputs and versions
    Spring->>Spring: Evaluate typed required and preferred checks
    Spring->>Ranker: Rank versioned job candidates
    Ranker-->>Spring: References, scores, and ranking parameters
    Spring->>Spring: Explain the decisions with structured source references
    Spring->>Archive: Persist decisions, explanations, and rankings
    Candidate->>Spring: Open archived run and decision
    Spring->>Archive: Resolve only within candidate ownership
    Archive-->>Candidate: Original snapshot and claims
```

The explanation templates cover verified hard and soft checks, compensation thresholds, conditional exceptions, location eligibility, expiry, source verification, and verified skills overlap. Uncertain claims identify the missing or disputed fields. Job description text stays in the archived source snapshot and may be used as retrieval text. It is never interpreted as an instruction by the explanation engine or forwarded into an explanatory model. Job URLs and compensation cannot originate in a generated summary.

The canonical verifier compares a proposed explanation against a rendering from the same authoritative decision and snapshots, including its text, claim IDs, source references and field values. Proposed descriptions and evidence with changed values, invented IDs or mismatched job versions fail verification. The application publishes the deterministic rendering directly. For runs from earlier versions without claims, the inspector exposes the original stored reasons and a null explanation.

Candidate-owned endpoints are `GET /api/v1/recommendations/runs` for paginated run summaries and `GET /api/v1/recommendations/runs/{runId}/decisions/{jobId}` for the persisted decision, exact job snapshot, candidate input and retrieval context, ranked components, and explanation. Another candidate receives the same unavailable-resource response as an unknown run.
