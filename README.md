# VerifiAI

VerifiAI is an independent engineering demonstration for recommendation reliability. A job can rank highly and still require five years of experience that the candidate does not have. VerifiAI separates ranking from eligibility so candidates can see which rules were applied, what evidence supports each outcome, and what changes when they update a preference.

**[Watch the 54-second captioned demo](docs/screenshots/verifiai-demo.mp4)** · [Explore the local replay](#run-locally) · [Read the reproducible benchmarks](docs/evaluation/benchmark-results.md)

The catalogue, personas and evaluation cases are synthetic. Publicly documented engineering requirements inspired the project. The measured results describe the included fixtures and local stack.

![Recorded candidate outcomes showing accepted, needs verification and rejected recommendations](docs/screenshots/recommendation-outcomes.png)

## How a decision is made

1. A candidate describes their preferences and previews proposed changes. Confirmed changes create a new typed preference version. Ambiguous edits retain the current version while asking for clarification.
2. PostgreSQL full-text search and pgvector rank potentially relevant jobs. The Java business service checks mandatory rules and assigns **Accepted**, **Needs verification**, or **Rejected** to each considered opportunity.
3. The inspector shows the exact rule and catalogue field behind the outcome. For the recorded senior role, its five-year requirement exceeds the candidate's recorded zero years. An undisclosed stipend instead requires verification.
4. Adding Pune changes the next run. The original run can still be opened with its original preference version, listing snapshot and decision evidence. The public demo lets visitors explore both recorded runs without signing in.

[Decision inspector](docs/screenshots/decision-inspector.png) · [Replay behaviour](docs/product/interactive-demo.md) · [Candidate onboarding](docs/product/candidate-onboarding.md)

## Evaluation evidence

| Verified on synthetic data | Result |
| --- | --- |
| Critical business validation | 110/110 passed |
| Independently specified preference and eligibility challenges | 11/19 on the earlier baseline, 19/19 after corrections |
| Template claims backed by source evidence | 53 verified |
| Evidence tampering probes | 14/14 detected across two evidence paths |
| Frozen evaluation coverage | 140 labelled scenarios and 30 ranking personas |

On 14 held-out personas, hybrid search reached 28.57% Precision@10 and PostgreSQL keyword search reached 27.86%. The labelled fixture ceiling was 29.29%. The final validated pipeline recorded 97.55% NDCG@10 with 92.14% result coverage. The experiment and [correction record](docs/audit/public-engineering-audit.md) preserve the ranking ties, earlier failures and how the corrections were verified.

![Evaluation dashboard with retrieval rankings and measured metrics](docs/screenshots/evaluation-dashboard.png)

[Critical validation view](docs/screenshots/evaluation-critical.png) · [Mobile evaluation view](docs/screenshots/evaluation-mobile.png) · [Metrics and denominators](docs/evaluation/metric-definitions.md) · [Frozen data provenance](docs/evaluation/dataset-design.md)

## Architecture and stack

| Component | Technology and responsibility |
| --- | --- |
| Browser workspace | React, TypeScript and Vite, served by nginx. Captures preference edits, decision inspection, historical runs and evaluation views. |
| Business API | Java 21, Spring Boot, Spring Security, JPA and Flyway. Owns candidate state, eligibility rules, source evidence, run history and access controls. |
| Intelligence API | Python, FastAPI, Pydantic, SQLAlchemy and Alembic. Proposes preference edits and retrieves ranked records. Supports deterministic token embeddings, local BGE and optional OpenAI configuration. |
| Storage | PostgreSQL 15 and pgvector, with separate service-owned schemas and database roles. |

[Architecture](docs/architecture/hld.md) · [API contracts](docs/architecture/api-contracts.md) · [Snapshot and ranking consistency](docs/architecture/adrs/0002-consistency-and-ranking.md) · [Privacy model](docs/security/privacy-model.md)

## Run locally

Use Docker with Compose and Python 3.12–3.14. From the repository root run:

```powershell
python scripts/local_env.py
docker compose up -d --build --wait
```

Open [the local workspace](http://127.0.0.1:5173) and select **Try Interactive Demo**. To exercise live candidate recommendations on a fresh synthetic installation, run `python scripts/demo.py` to load the catalogue, then sign up from the workspace. If the sample listing dates have aged, run `python scripts/generate_catalogue.py` first in that demo checkout. The import changes the bundled demonstration accounts. Compose binds the browser and business API to loopback. [Setup and provider modes](docs/operations/deployment-guide.md)

### Reproduce the checks

Use a clean checkout with the frozen dataset. The challenge runner imports additional synthetic listings, so use a separate Compose project and database volume for the baseline demo. On Linux or macOS use `.venv/bin/python` in place of the Windows virtual environment command.

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install './ai-service-python[test]'
.\.venv\Scripts\python.exe scripts/evaluate.py --split all --publish --assert-complete
python docs/audit/run_challenges.py --checkout . --url http://127.0.0.1:8080 --ranking --assert-passed --output challenge-results.json
```

The default configuration verifies the critical suite without a provider key. To compare the archived semantic ranking results, start with `docker compose -f docker-compose.yml -f scripts/compose.semantic.yml up -d --build --wait` and repeat the held-out evaluation with `--split held-out --repeats 3 --publish`. A fresh BGE cache downloads public model weights. Use the [verification workflow](.github/workflows/verify.yml) for native tests, PostgreSQL integration, seeded end-to-end checks and Playwright setup.

## Known limits

- Relevance labels are synthetic and fixture-authored. Ranking gains were modest on this cohort, and the strict top-ten metric is constrained by sparse labels. Real-world relevance, scale and production impact remain unmeasured.
- Demonstration extraction uses a bounded grammar. The OpenAI integration remains optional and live-provider verification is unreported here.
- The public replay is read-only. Hosting a service with real candidate data would require a deployment-specific identity, data retention and security review.

[Attribution](ATTRIBUTION.md)
