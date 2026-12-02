# Observability

Begin with the `X-Correlation-ID` returned by the request or the run ID. Spring request logs show method, status and elapsed milliseconds. A failed run logs a sanitized reason and the business run ID. FastAPI trace rows log request correlation, operation, outcome and duration. Inspect both with `docker compose logs business intelligence` in an authorized environment.

Spring Actuator readiness checks the business PostgreSQL connection. The intelligence readiness endpoint independently checks its schema and embedding extension. Admin-only Actuator metrics include `verifiai.recommendations.duration`, `verifiai.retrieval.duration`, and `verifiai.validation.decisions`. Evaluation summaries also record median and P95 latency and failures. Provider token costs remain unavailable in offline runs.

Public application diagnostics do not need database access or administrative metrics. Use bounded operational logs that omit request bodies and credential headers.
