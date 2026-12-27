# Dellivery NDR Rescue: architecture

## System boundary

One Java 21-targeted Spring Boot service serves the browser frontend, APIs, ingestion and follow-up schedulers, and persistent write-back worker. MySQL stores the local operational state; the TMS sandbox remains authoritative for shipment changes. Railway runs the container and persistent MySQL service.

```mermaid
flowchart LR
    T[TMS sandbox] -->|Paginated NDR polling| P[Ingestion and deduplication]
    P --> DB[(MySQL)]
    O[Authorized operator dashboard] --> C[Conversation service]
    U[Private customer web chat] <--> C
    E[Evaluator API with supplied sandbox key] <--> C
    C <--> DB
    C -->|Confirmed request| Q[Durable write-back queue]
    Q --> W[Idempotent worker / retry and verification]
    W <--> T
    W --> DB
    S[Reminder and escalation scheduler] --> C
    DB --> R[Public numeric aggregates]
    R --> V[Read-only reviewer view]
    DB --> O
```

## Data model

```mermaid
erDiagram
    TENANTS ||--o{ SHIPMENTS : owns
    SHIPMENTS ||--o{ NDR_EVENTS : has
    NDR_EVENTS ||--o| CONVERSATIONS : starts
    CONVERSATIONS ||--o{ MESSAGES : records
    CONVERSATIONS ||--o{ WRITEBACK_OPERATIONS : requests
    TENANTS ||--o{ BRAND_CONFIGS : configures
    TENANTS ||--o{ AUDIT_LOGS : records
    CONVERSATIONS ||--o{ AUDIT_LOGS : references
    CONVERSATIONS ||--o| EVAL_CONVERSATION_SESSIONS : evaluator_session
    CONVERSATIONS ||--o| CUSTOMER_CHAT_SESSIONS : chat_session
```

| Table | Purpose and key constraints |
|---|---|
| tenants | Unique external tenant fingerprint; encrypted sandbox API key. |
| shipments | Unique tenant + AWB; shipment status, language, COD data, opt-out and next-attempt state. |
| ndr_events | Unique shipment + external event ID; reason, status and attempt number. |
| conversations | UUID; unique NDR event; state, language, outcome, human takeover, reminders and concurrency version. |
| messages | Conversation reference, sender, masked text, encrypted private text, timestamps and detected intent/language. |
| writeback_operations | Conversation reference and unique idempotency key; encrypted request, status, attempt count, retry time, lease and completion. |
| audit_logs | Tenant and optional conversation references; actor, action and timestamp. |
| brand_configs | Per-tenant brand settings schema; policies not wired end-to-end. |
| eval_conversation_sessions | Separate opaque evaluator session ID mapped to conversation and tenant. |
| customer_chat_sessions | Opaque per-conversation customer chat token with expiry. |

See the Flyway SQL migrations in `backend/src/main/resources/db/migration/` for authoritative columns and constraints.

## Flow and reliability

1. Poll TMS pages and persist NDRs by tenant/shipment/event identifiers, avoiding repeat imports.
2. Start a reason- and language-aware conversation. Deterministic intent and detail extraction supports English, Hindi, Hinglish and Tamil. The state machine collects missing fields, validates dates/slots and pin codes, and requires explicit confirmation before eligible write actions.
3. Store the confirmed write request before execution. Use an idempotency key, concurrency control, bounded retries, and TMS state verification. A pending or failed operation never produces a false success message.
4. Preserve masked timeline/audit records. Human takeover pauses automated replies/reminders. Silence triggers bounded follow-up and escalation instead of automatic RTO; STOP suppresses further messages.
5. Evaluator endpoints isolate sandbox tenants using the supplied tenant key and return the required message contract. Operator endpoints require their own secret. The optional reviewer endpoint uses a fixed default tenant and returns only allowlisted numeric aggregates.

## Trade-offs and limitations

| Decision | Benefit | Limitation |
|---|---|---|
| Deterministic multilingual Java logic instead of runtime LLM calls | Reproducible behavior, explicit guardrails, zero model API fees | Unseen phrasing may need rule changes; supplied-data results are not generalization claims. |
| Polling instead of a webhook dependency | Simple sandbox-compatible ingestion | Polling interval affects freshness and adds requests. |
| Persistent queue with idempotency and verification | Survives retries and lost responses | Extra database state and asynchronous delay. |
| MySQL and a single deployable service | Straightforward setup and transactional state | Scale-out, production operations and stronger isolation need more validation. |
| Browser chat instead of real WhatsApp | Demonstrates workflows without external messaging credentials | No delivery receipts or real outbound messages. |
| Shared operator secret and opaque customer links | Pilot access controls with limited public reviewer exposure | Production would need role-based accounts, consent, retention, token rotation and abuse controls. |

## Evaluation and next work

The 300 supplied conversations were replayed offline using real Java logic, a fixed date and simulated TMS/repositories. Five smoke scenarios were separately verified against live sandbox TMS state in local and Railway deployments on 27 December 2026. Neither proves final delivery success or actual RTO reduction. Measure held-out conversation accuracy, real delivery outcomes, RTO rate, opt-outs, operator workload and total cost per delivered rescue before a production rollout.

See [implementation details](docs/architecture.md), [deployment](docs/deployment.md), [walkthrough](docs/walkthrough.md), and [AI usage](AI_USAGE.md).