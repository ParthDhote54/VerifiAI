# High-level design

The final deployment serves React through a same-origin nginx gateway. Evaluation runs persist under the intelligence schema and expose sanitized summaries through Spring's authorized API. [Evidence](explanation-evidence.md) · [Feedback](feedback-personalization.md) · [Deployment](../operations/deployment.md)

```mermaid
flowchart LR
    Visitor[Candidate browser] --> Gate[nginx and React]
    Gate --> |Same-origin API| Java[Spring Boot]
    Operator[Synthetic evaluation runner] --> |Admin API| Java
    Java --> |Authenticated typed REST| Python[FastAPI]
    Java --> Business[(Business schema)]
    Python --> Intelligence[(Intelligence schema and pgvector)]
    Python -. Opt-in live mode .-> Provider[Authorized model provider]
```

The original core service and recommendation flows follow.

```mermaid
flowchart LR
    C[Candidate or catalogue administrator] -->|HTTPS and Basic auth| J[Spring Boot business API]
    J -->|Versioned JSON and service bearer| P[FastAPI intelligence API]
    J --> B[(PostgreSQL business schema)]
    P --> A[(PostgreSQL intelligence schema and pgvector)]
    P -->|Optional configured provider| M[LLM or embedding provider]
```

Compose listens on loopback for Spring. The intelligence API and database stay on the Compose network. Each service connects with its own database user. A reverse proxy terminates TLS for any deployment beyond local use.

```mermaid
sequenceDiagram
    participant C as Candidate
    participant J as Spring Boot
    participant P as FastAPI
    C->>J: Message with expected version
    J->>P: Message and preference snapshot
    P-->>J: Typed proposals and source spans
    J->>J: Recheck version and apply atomically
    J-->>C: New state or clarification
    C->>J: Start recommendation run
    J->>J: Persist RUNNING run and snapshot
    J->>P: Index and search versioned job snapshots
    P-->>J: Ranked job IDs, hashes and scores
    J->>J: Validate facts and persist decisions
    J-->>C: Terminal run and grouped results
```

AI failure leaves preference state untouched. Recommendation runs have an explicit failed state. On-demand indexing repairs cache misses before search. A run interrupted by a service crash is reported as failed on its next read after the execution deadline. The client can create a new run.
