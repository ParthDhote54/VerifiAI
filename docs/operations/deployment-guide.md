# VerifiAI deployment guide

Use Java 21 and Maven for native backend tests, Python 3.12–3.14 for utility scripts, Node 22.12+ or 24 for frontend work, and Docker Desktop or a compatible Docker Compose installation. Local browser tests use Chrome or a Playwright-managed Chromium.

```powershell
python scripts/local_env.py
docker compose -f docker-compose.yml -f scripts/compose.semantic.yml up -d --build --wait
```

Open [the workspace](http://127.0.0.1:5173), [the API schema](http://127.0.0.1:8080/swagger-ui.html), or [provider status](http://127.0.0.1:8080/api/v1/about). Sign up from the home page, or choose **Try Interactive Demo** for the recorded synthetic workflow. On an empty synthetic installation, run `python scripts/demo.py` to load the fixture catalogue before testing live recommendations. The script uses local operator credentials and changes seeded candidate preferences, so run it only against synthetic installations. The public replay is available before seeding.

| Mode | How to start | Runtime |
| --- | --- | --- |
| Local deterministic | `docker compose up -d --build --wait` | Deterministic preference parser and token vectors |
| Local semantic | Add `-f scripts/compose.semantic.yml` | Local BGE and deterministic extraction by default |
| Authorized OpenAI with BGE | In the private `.env`, set `VERIFIAI_PREFERENCE_PROVIDER=openai` and an approved `OPENAI_API_KEY`, then start the semantic overlay | Configured OpenAI preference model and local BGE. Use `python scripts/live_ai_smoke.py --approve-live` only with authorization |
| Restricted hosted demo | Use a dedicated synthetic environment and add `-f scripts/compose.hosted-demo.yml` with an approved HTTPS `VERIFIAI_ALLOWED_ORIGINS` | Public recorded replay, write-disabled business API, secure cookies, local Basic disabled and paid providers disabled |

Changing an embedding provider does not overwrite old vectors or archived candidate decisions. The intelligence service keys vectors by job identity, content hash and model identity. A new run indexes missing snapshots for the active model before searching. Allow realistic time for the first BGE weight download in an empty cache. The inference container warms the local model before reporting ready. Inspect `/api/v1/about` for actual observed provider state. [Architecture](../architecture/hld.md)

Place approved hosted demo traffic behind an HTTPS edge. Publish only the frontend's loopback port through that edge. Restrict public routes to `/`, `/assets/*` and `/api/v1/about`. Keep private API and Swagger routes behind operational access controls. An isolated hosted stack should use newly generated secrets, persistent database storage and backed-up volumes. The supplied profile refuses to start hosted mode with local Basic or insecure cookies. [Hosted overlay](../../scripts/compose.hosted-demo.yml) · [Resource measurements](../testing/performance-report.md)

The localhost rehearsal used a read-only synthetic stack. A hosted edge requires independent TLS, forwarding and abuse-control verification. A process-cold BGE probe with cached model files took 8.33 seconds including the first batch. [BGE probe](../testing/product-evidence/bge-probe.json)

Use `docker compose stop` to pause a stack while retaining data. Avoid `down --volumes` on a persistent environment. [Credential rotation](../security/credential-management.md) · [Recovery](failure-recovery.md)
