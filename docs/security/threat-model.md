# Threat model

| Boundary or risk | Control and residual exposure |
| --- | --- |
| Browser and candidate records | Spring checks every owned candidate, preference, run, inspector and feedback lookup. The browser holds local login state in memory. Profile deletion is an owned transaction. Basic accounts are demonstration accounts and require TLS and independent account lifecycle controls on any hosted deployment. |
| Browser mutations, CSRF and XSS | Mutations check allowed `Origin` and browser fetch metadata. No session cookies or permissive CORS. React renders notes and descriptions as text. Frontend CSP and security headers narrow browser execution. |
| Model or job text | Job descriptions enter retrieval and evidence storage as data. Preference requests send the current message and structured memory. OpenAI has one validated read tool and bounded continuation. Java verifies required constraints and builds deterministic claims from the archived snapshot. |
| Privilege and spend | Import, evaluation publication and operational metrics require admin. Only the gateway and local business HTTP port are published by default. Read-only mode blocks mutations even with valid credentials. Protected expensive paths share a process-local concurrency limit and per-account budgets. Hosted deployment requires an edge rate limit for unauthenticated traffic and a provider project budget. |
| Service and PostgreSQL boundaries | Private FastAPI uses a rotated bearer secret. PostgreSQL schema owners use distinct passwords and permissions. User data is bound in SQL parameters. Backups are sensitive and verification uses an isolated database. |
| Dependency and resource risks | Pinned dependencies, lockfile, request ceilings, bounded ranking catalogue, service timeouts and container limits are verified locally. Advisory databases change over time. The deployment runbook covers repeat scans and image updates. |

No candidate name or protected personal trait is an input to ranking. Region and work authorization are used only for disclosed job restrictions. Evaluation publication carries synthetic evidence only and is restricted to operators.
