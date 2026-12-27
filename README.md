# Dellivery NDR Rescue

A Java/Spring Boot delivery-recovery agent and operations workspace for failed
cash-on-delivery shipments. Built for the Dellivery FDE pilot using a hosted TMS
sandbox, MySQL persistence, an original WhatsApp-style browser chat and a
human-in-the-loop dashboard.

## Verified pilot results

- 2,000 NDR events imported and visible in the local operations workspace.
- 5/5 live TMS smoke scenarios verified: reattempt, address update (including
  invalid PIN correction), prepaid link, confirmed RTO, and STOP.
- 300/300 supplied conversations passed strict offline replay
  (94 English, 69 Hindi, 88 Hinglish, 49 Tamil).
- 183 simulated recovery actions, 300/300 replay safety checks, zero replay errors.
- One Hindi-script reminder, followed by human escalation, verified in browser.
- Customer chat, operator takeover, filters and timeline verified locally.

These are supplied-data replay results, not held-out accuracy or measured final
delivery success. The replay uses the real Java services with simulated
TMS/repositories and a fixed date. The agent uses deterministic multilingual
intent, slot and workflow logic; there are no external LLM API charges. Actual
channel, infrastructure, labor and final-delivery costs are unmeasured. It does
not claim 100% accuracy in production.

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

Java 21 target, Spring Boot 4, Maven, JPA, Flyway, MySQL 8, native HTML/CSS/JS.
One Spring Boot service serves the frontend, APIs and scheduled workflows.
See [discovery](docs/discovery.md), [architecture](docs/architecture.md),
[deployment](docs/deployment.md), and [walkthrough](docs/walkthrough.md).

## Local setup

Prerequisites: Java 21+, Maven 3.9+, MySQL 8, an isolated TMS sandbox key.
Create a database, provide the JDBC credentials and app secrets via the local
properties file or environment variables; never commit those values.
See the backend's configuration property names and deployment profile.

From the backend directory in PowerShell:

```powershell
$env:OPS_ACCESS_TOKEN = [guid]::NewGuid().ToString("N")
Set-Clipboard $env:OPS_ACCESS_TOKEN
$env:EVAL_ENABLED = "true"
mvn spring-boot:run
```

Open `http://localhost:8000/index.html` and paste the operator token.
Select an uncontacted NDR, start rescue and open the private customer chat URL.
The web channel is a simulation, not the WhatsApp Business API or a real outbound
messaging integration. Optional bounded outreach creates conversations but does
not deliver external messages.

## Required evaluator API contract

Enable only for grading with `EVAL_ENABLED=true`. No additional required
headers or fields are added to these hooks.

```http
POST /api/eval/conversations
Content-Type: application/json

{"awb":"<sandbox-awb>","tms_api_key":"<sandbox-tenant-key>"}
```

Response has `conversation_id` and `messages: [{"text":"..."}]`.

```http
POST /api/eval/conversations/{id}/messages
Content-Type: application/json

{"text":"Tomorrow morning"}
```

Response: `{"messages":[{"text":"..."}]}`. Confirmed eligible changes are
processed and verified before the endpoint returns. Failures are reported
honestly rather than falsely confirmed.

## Tests

From `backend/`:

```powershell
mvn clean "-Dtest=ContextualInterpretationTest,IntentRecognitionServiceTest,DeliveryDetailsServiceTest,WritebackExecutionServiceUnitTest,EvaluationControllerContractTest,OpsAccessTest,ReminderServiceUnitTest,PilotSecurityFilterTest" test
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\eval\run-pilot.ps1 -PilotZip "C:\path\to\pilot.zip"
```

No pilot data is committed. The runner takes a locally supplied ZIP and
writes only sanitized aggregate/case-ID results under
[backend/eval/results](backend/eval/results/).
Use the separate live smoke script with isolated sandbox tenants and the
deployed/local eval hooks enabled.

## Safety and limitations

Masked ordinary transcripts, encrypted private message/context and tenant
credentials, explicit audited operator transcript access, token-gated ops and
customer chat links, per-tenant TMS access, STOP suppression, bounded retry,
confirmed writes, and no automated refunds or discounts. Human takeover pauses
agent messages and reminders. One reminder then escalation, never an automatic
return for silence. Actual production needs role-based operator accounts,
customer-level consent across shipments, channel delivery receipts, retention
controls, stronger operator policy controls and a final delivery feed.

The default ops token is a shared pilot secret, not production identity
management. Evaluation endpoints are flag-gated and intentionally expose the
specified contract. Ordinary developer test routes are disabled in deployment.