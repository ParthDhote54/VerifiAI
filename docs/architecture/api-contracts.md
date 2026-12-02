# API contracts

Additional Phase 5–10 routes keep the same `/api/v1` base. Browser requests use nginx's same-origin gateway, and the backend enforces ownership and mutation limits.

| Route | Access and behavior |
| --- | --- |
| `GET /about` | Public preference mode, embedding mode and read-only status. |
| `GET /recommendations/runs` | Owner-scoped paginated run summaries. |
| `GET /recommendations/runs/{id}/decisions/{jobId}` | Owner-scoped immutable decision, scoped candidate inputs, ranking, explanation and evidence. Evidence version is content hash plus source update timestamp. |
| `GET`, `POST /feedback` | Candidate history and idempotent submission against an owned run and job. `PREFERENCE` scope requires a note and expected preference version. |
| `DELETE /feedback/{id}` | Owner withdraws a job-scoped exclusion and preserves its history. |
| `DELETE /candidates/me` | Owner deletes private candidate state and dependent business records. |
| `GET /evaluations/runs`, `GET /evaluations/runs/{id}` | Authenticated synthetic metrics, history and case details. |
| `POST /evaluations/runs`, `POST /evaluations/predict`, `POST /evaluations/preferences` | Admin-only publication and bounded synthetic replay. |

Read-only mode returns 403 on writes. Expensive routes can return 429 with `Retry-After`. The business API keeps the original modes and adds `HYBRID_IMPROVED` as an explicit experiment.

All paths use `/api/v1` externally and `/internal/v1` between services. JSON field names use camelCase. `X-Correlation-ID` accepts a bounded identifier and appears in responses and logs. Public errors use `{code,message,correlationId}`. OpenAPI at `/v3/api-docs` and the internal FastAPI schema describe request validation and response fields.

| Public method and path | Body or query | Result |
| --- | --- | --- |
| POST `/candidates` | Name, years of experience, skills | 201 owned candidate. One profile per login, with 409 for repeat creation. |
| GET, PUT `/candidates/{id}` | PUT replaces profile fields with `version` precondition | 200 owned candidate or 404. Stale writes return 409. |
| GET `/candidates/me` | Current authenticated candidate | 200 owned profile or 404. |
| GET `/preferences` | Current authenticated candidate | 200 version and rules. |
| GET `/preferences/history` | `page`, `size` | 200 versioned events with newest first. |
| POST `/preferences/messages` | `expectedVersion`, `message` | 200 updated rules or clarification. |
| POST `/preferences/operations` | `expectedVersion`, typed `operations` | 200 updated state or clarification. |
| POST `/jobs/import` | Batched `jobs` | 200 per-job classification and aggregate counts. Replay uses stable `source` + `sourceId`. Admin only. |
| GET `/jobs` | `page`, `size`, optional `role`, `employmentType` | 200 normalized jobs, stable pagination and provenance. |
| POST `/recommendations/runs` | `limit`, retrieval `mode` | 201 terminal run. Each explicit call creates a new run. |
| GET `/recommendations/runs/{id}` | Owned run UUID | 200 run or 404. |

Page indexes are zero-based and sizes range from 1 to 100. Public endpoints reject unauthenticated requests with 401 and forbidden roles with 403. Invalid payloads return 400 or 413. Dependencies can return 502, 503 or 504 on preference extraction. Recommendation dependency errors are stored on the run.

The bearer-authenticated internal API exposes `POST /preferences/extract`, `POST /jobs/index`, and `POST /jobs/search`. Extraction accepts the version and rules snapshot, optional recent context and message, and returns bounded structured operations plus clarifications. Index accepts typed job documents and returns counts. Search accepts versioned job references, candidate search text, personalization signals, mode and limit. Search returns exact job IDs and hashes with inspectable score components. Search modes include `KEYWORD`, `SEMANTIC`, and `HYBRID`. `GET /health` is liveness. `GET /ready` checks the migrated database and extension.
