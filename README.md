# Dellivery NDR Rescue

A Java/Spring Boot delivery-recovery agent and operations workspace for failed cash-on-delivery (COD) shipments. Built for the Dellivery Forward Deployed Engineer (FDE) pilot using a hosted TMS sandbox, MySQL persistence, an original WhatsApp-style browser chat and a human-in-the-loop dashboard.

## Live deployment

- **Application:** [Operations dashboard](https://dellivery-ndr-rescue-production-b0b49c6b.up.railway.app/index.html)
- **Health check:** [Backend health](https://dellivery-ndr-rescue-production-b0b49c6b.up.railway.app/actuator/health)
- **Hosting:** Railway, Docker and persistent MySQL
- **Evaluator base URL:** `https://dellivery-ndr-rescue-production-b0b49c6b.up.railway.app`

The evaluator API is enabled for grading. The operations dashboard requires an operator access token, which is shared separately with authorized reviewers. Credentials and customer chat access links are never committed to the repository.

## Verified pilot results

| Check | Result |
|---|---|
| Local NDR ingestion | 2,000 events imported |
| Live TMS smoke tests (local and Railway) | 5/5 passed in each environment |
| Strict supplied-conversation replay | 300/300 passed |
| Replay language matching | 300/300 |
| Replay safety checks | 300/300 passed |
| Replay runtime errors | 0 |
| Verified simulated recovery actions | 183 |
| External model API cost | INR 0 (deterministic Java agent) |
| Cloud developer test API | HTTP 404 |
| Cloud unauthenticated operator API | HTTP 401 |

Cloud verification was completed on 27 December 2026. The backend health check was UP, Flyway validated all five migrations, the ops dashboard loaded live TMS records, and all five smoke scenarios were verified against the TMS sandbox:

- Re-attempt scheduling and duplicate reschedule prevention.
- STOP opt-out and suppression of further agent messages.
- Corrected address and landmark, including rejection of an invalid pincode.
- Prepaid payment-link creation (payment remains pending).
- Confirmed return-to-origin (RTO).

### Offline replay by language

| Language | Strict passes / supplied cases |
|---|---:|
| English | 94/94 |
| Hindi | 69/69 |
| Hinglish | 88/88 |
| Tamil | 49/49 |
| **Total** | **300/300** |

Customer web chat, human takeover, filters, shipment timeline, and a single Hindi-script reminder followed by human escalation were also verified locally.

The replay uses the real Java services with simulated TMS and repositories and a fixed delivery calendar. These are supplied-data results, not held-out accuracy or measured final-delivery success. The agent uses deterministic multilingual intent, detail extraction and workflow logic, without external LLM API calls. Actual channel, infrastructure, labor and cost per successfully delivered rescue are unmeasured.

## Architecture

```mermaid
flowchart LR
    A[TMS sandbox] --> B[Paginated polling]
    B --> C[(MySQL)]
    C --> D[Conversation orchestrator]
    D <--> E[Customer web chat]
    D --> F[Persisted write-back queue]
    F --> G[Idempotent worker]
    G --> A
    C --> H[Operations dashboard]
    H --> D
    D --> I[Reminder and escalation scheduler]
```

**Technology stack:** Java 21 target, Spring Boot 4, Maven, Spring Data JPA, Flyway, MySQL and native HTML/CSS/JavaScript. One Spring Boot service serves the frontend, APIs and scheduled workflows. Local development used MySQL 8; the Railway database reported MySQL 9.7, and the deployed migrations and smoke tests passed despite Flyway's newer-version compatibility warning.

The TMS client handles pagination, a 30-request-per-minute per-key limit, retries with backoff, and idempotent write-back. A confirmed request becomes a persisted operation; the worker verifies the resulting TMS state before announcing success. Lost-response recovery and retry behavior are covered by reliability tests.

### Documentation

- [Discovery note](docs/discovery.md)
- [Dataset analysis](docs/dataset-analysis.md)
- [Architecture](docs/architecture.md)
- [Implementation plan](docs/implementation-plan.md)
- [Deployment runbook](docs/deployment.md)
- [Walkthrough](docs/walkthrough.md)

## Local setup

Prerequisites: Java 21+, Maven 3.9+, MySQL 8 and an isolated TMS sandbox key.

1. Create a MySQL database and application user with migration permissions.
2. Configure the JDBC credentials, TMS key, encryption key and operator token through private local properties or environment variables. See [deployment configuration](docs/deployment.md) and `backend/.env.example`. Never commit real credentials.
3. From the backend directory, run:

```powershell
$env:OPS_ACCESS_TOKEN = [guid]::NewGuid().ToString("N")
Set-Clipboard $env:OPS_ACCESS_TOKEN
$env:EVAL_ENABLED = "true"
mvn spring-boot:run
```

Open `http://localhost:8000/index.html` and paste the operator token. Select an uncontacted NDR, start rescue and open its private customer chat link. The browser channel simulates a WhatsApp-style interaction, not the WhatsApp Business API or external message delivery.

## Required evaluator API contract

Enable these hooks only for grading using `EVAL_ENABLED=true`. No additional required headers or fields are added to the specified contract.

### Start an NDR conversation

```http
POST /api/eval/conversations
Content-Type: application/json

{"awb":"<sandbox-awb>","tms_api_key":"<sandbox-tenant-key>"}
```

Example response shape:

```json
{"conversation_id":"<conversation-id>","messages":[{"text":"Hello! This is Dellivery delivery support."}]}
```

### Send a customer message

```http
POST /api/eval/conversations/{id}/messages
Content-Type: application/json

{"text":"Tomorrow morning"}
```

Response shape:

```json
{"messages":[{"text":"<agent reply>"}]}
```

The agent processes and verifies eligible confirmed TMS changes before the evaluator endpoint returns. It reports failures honestly instead of falsely confirming a shipment update. Confirmation, date/slot rules, pincode serviceability and STOP are enforced by the workflow.

## Testing

From `backend/`, run the focused unit and contract tests:

```powershell
mvn clean "-Dtest=ContextualInterpretationTest,IntentRecognitionServiceTest,DeliveryDetailsServiceTest,WritebackExecutionServiceUnitTest,EvaluationControllerContractTest,OpsAccessTest,ReminderServiceUnitTest,PilotSecurityFilterTest" test
```

Replay the supplied pilot pack locally:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\eval\run-pilot.ps1 -PilotZip "C:\path\to\pilot.zip"
```

No original pilot ZIP or raw customer data is committed. The replay runner writes only sanitized aggregate and case-ID results under [backend/eval/results](backend/eval/results/).

Run the live smoke test against Railway (with the grading hooks enabled):

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\eval\live-smoke.ps1 -BackendUrl "https://dellivery-ndr-rescue-production-b0b49c6b.up.railway.app"
```

The smoke test creates isolated sandbox tenants and verifies the authoritative TMS state; it does not use the default operations tenant's credentials.

## Deployment

The Dockerfile is in `backend/`. The Railway service builds from `/backend`, uses the `deploy` Spring profile, listens on port 8000 and connects to the private MySQL service. Flyway creates and validates the schema. Keep the encryption key stable across deployments so existing encrypted records remain readable.

Set secrets through Railway's Variables tab, never in source files. The default deployment disables developer test routes and enables polling, scheduled write-back and reminders. Optional bounded outreach is disabled by default; it can create browser-chat conversations but does not deliver external messages. Keep the Railway service and its database available throughout grading. The trial deployment is not a permanent uptime guarantee.

## Safety and limitations

- Masked ordinary transcripts; encrypted private messages, conversation context and tenant credentials; audited private transcript access.
- Token-gated operations and customer chat links, per-tenant TMS access, STOP suppression, bounded retries and verified writes.
- No automated refunds or discounts; no collection of OTPs, card details or payment PINs.
- Human takeover pauses agent messages and reminders. One reminder is followed by escalation, never an automatic return for silence.
- The shared operator token is pilot authentication, not production role-based identity management. Evaluation hooks are flag-gated and intentionally exposed for the specified grading contract.
- Brand-specific configurable policies are not wired end-to-end. Outbound voice and real WhatsApp delivery are not implemented. Production use also requires customer-level consent across shipments, retention and access controls, delivery receipts and a final-delivery feed.

The dashboard's rescue metric counts verified recovery actions, not parcels proven to have been delivered. A real rollout should measure RTO rate, actual re-attempt delivery success, time to resolution, opt-out rate, incorrect write-backs and total cost per delivered rescue.
