# Dependency failure and recovery

Spring starts an owned recommendation with an immutable candidate and catalogue snapshot. Remote search occurs outside the business snapshot transaction. A timeout or service outage records a failed outcome. A scheduled transaction reconciles overdue runs in batches, including after a process restart. Row locks serialize reconciliation and completion. A caller can inspect run history after a lost HTTP response before deliberately starting a new run.

Embedding writes use job hash and model versions. Changed job content is indexed independently when needed. The search request supplies exact catalogue references. FastAPI rejects stale or incompatible embeddings. Indexing retries are bounded and safe on the idempotent key. Candidate preference and feedback mutations serialize under the candidate lock and enforce expected versions.

For PostgreSQL interruption, restore database health first and confirm both readiness probes. Use the correlation ID for error traces. Revisit an existing successful run to verify persisted decisions and then execute a fresh run. Restore archives only in the isolated procedure documented separately.
