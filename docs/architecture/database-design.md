# Database design

Flyway V3 adds candidate work eligibility and model provenance on preference events. V4 records feedback and enforces run plus candidate ownership with a composite foreign key. V5 expands the persisted ranking mode. Each archived run stores the candidate's professional inputs and preference version, the catalogue snapshot, final decision reasons, rankings and explanation references. Deleting an owned candidate removes dependent business records in one transaction. Evaluation results remain synthetic and independent. Alembic 0002 stores evaluation metadata, typed metrics and individual outcomes under the intelligence schema.

| Schema | Relation | Ownership and integrity |
| --- | --- | --- |
| `business` | `candidate` | Owned by one unique configured login. UUID primary key, optimistic row version and effective preference version. Skills and preferences use typed JSON documents. |
| `business` | `preference_event` | Candidate FK, unique candidate/version, normalized operations and supporting evidence. |
| `business` | `job_opportunity`, `job_source` | Unique canonical fingerprint and source identity. Each alias references a canonical opportunity and preserves its own provenance. Indexed role, employment type and normalized identity support catalogue queries and deduplication. |
| `business` | `recommendation_run` | Candidate FK, lifecycle state, preference version and immutable snapshot, terminal decisions and search scores. Separate indexes support candidate history and status lookup. |
| `business` | `audit_event` | Candidate FK where applicable, actor, action, object ID and timestamp. Logs omit bodies and credentials. |
| `intelligence` | `job_embedding` | Job ID, content hash and model composite key. Includes unindexed exact-search vector, full-text vector, dimension and generation time. No cross-schema foreign key. |
| `intelligence` | `ai_trace` | Correlation ID, operation, configured provider, outcome and duration. |

Spring Flyway and Python Alembic migrate independently. Database bootstrap creates roles and installs pgvector. Compensation uses decimal amounts, an explicit currency, period and kind. Annual base salary compares with monthly base salary using a factor of twelve. Annual CTC and stipend remain different kinds. Missing facts use null. Recommendation payloads embed the source snapshot for evidence after catalogue updates.
