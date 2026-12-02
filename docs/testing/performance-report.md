# Local performance verification

Measured on 2026-12-01 in an isolated Compose project. Windows AMD64 host, 12 logical processors, Docker Desktop with 7,591 MB available, Temurin 21 and Python 3.14.2. The isolated workload used deterministic extraction and token embeddings through pgvector. Neither OpenAI nor a network model was involved.

| Canonical jobs | Ingest batch | Initial post-import HTTP | Warm HTTP median / P95 | Concurrency-three HTTP median / P95 | Warm Java run median / P95 | Warm retrieval median / P95 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 255 | 3.39 s for 256 listings | 1.14 s | 495 / 1,695 ms | 1,804 / 2,419 ms | 114 / 576 ms | 10 / 18 ms |
| 1,000 | 8.13 s for 745 additional listings | 4.44 s | 1,856 / 3,857 ms | 3,924 / 7,247 ms | 297 / 476 ms | 20 / 90 ms |

Each size used one initial request and eight sequential plus eight bounded concurrent requests with zero observed execution errors. The first request after ingestion includes any missing embeddings, search and archival. The 1,000-job first request reuses compatible cached versions from 255. The HTTP column includes authentication, request and response processing. The larger gap between Java run time and client latency identifies a follow-up measurement area around snapshot serialization and transfer. Component-level profiler attribution was unavailable. [Raw results](performance-results.json)

An idle warm four-container BGE stack used about 389 MiB for Spring, 294 MiB for FastAPI, 79 MiB for PostgreSQL and 10 MiB for nginx in `docker stats --no-stream`. An isolated business container restart reached HTTP readiness in 24.75 seconds including Docker overhead. BGE ranking latency is reported separately in the held-out evaluation. The application bounds a run to 1,000 jobs and the test did not cover 5,000 or 10,000 jobs.
