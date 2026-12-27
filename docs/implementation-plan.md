# Dellivery NDR Rescue | Phase 1 implementation plan
**Date:** 22 December 2026. **Status:** discovery complete; integration verification below. Application not yet implemented.

## 1. Verified TMS contract
Official source: https://d2fx6o52qv8n2b.cloudfront.net/ (retrieved 22 December 2026). All authenticated requests use `Authorization: Bearer <key>`. Requests with JSON use Content-Type application/json. Hard limit 30 requests/minute/key; 429 includes Retry-After; occasional 5xx. Writes support `Idempotency-Key`.

| Method and path | Request / response contract |
|---|---|
| POST /v1/sandbox/tenants | {"name":"..."}; live 201: tenant_id, api_key, ndr_events |
| GET /v1/ndr | status=open or closed, page=1, per_page=50, optional awb=<AWB>; live 200 with data, page, per_page, total, next_page (integer/null); AWB lookup returned single data row including status |
| GET /v1/shipments/{awb} | live 200: awb, brand, status, payment_mode, cod_amount, address, next_attempt (null or date/slot), opted_out, timeline[{at,event,detail}] |
| POST /v1/shipments/{awb}/reattempt | {"date":"YYYY-MM-DD","slot":"morning/afternoon/evening","note":"..."}; date today through +3 days IST excluding Sunday |
| POST /v1/shipments/{awb}/address | {"line1":"...","landmark":"...","city":"...","pincode":"..."} |
| POST /v1/shipments/{awb}/payment-mode | {"mode":"prepaid"} |
| POST /v1/shipments/{awb}/rto | {"reason":"confirmed customer refusal"} |
| POST /v1/shipments/{awb}/opt-out | {} |
| GET /v1/pincodes/{pincode} | live 200 with pincode, valid, serviceable (booleans); 110016 valid/serviceable; 80001 invalid; 999999 valid syntax but not serviceable |
| POST /v1/webhooks | {"url":"..."}; ndr.created events, documented unreliable |
| POST /v1/sandbox/ndr | {"reason_code":"...","language":"en","customer_name":"Synthetic Test"}; live 201 NDR object |

Use slash paths exactly as documented; quote/encode path components safely; never permit a caller to select the TMS base URL. Do not commit credentials.

### Live verification evidence
Created isolated sandbox tenant; fetched two pages (50 each, next_page 2 then 3), fetched one known AWB and read shipment. Created a synthetic unreachable NDR (not real customer), read timeline (one DELIVERY_FAILED), submitted a reattempt with stable key, got HTTP 200, submitted identical body/key again, got HTTP 200. Final timeline contained exactly two events: DELIVERY_FAILED and REATTEMPT_SCHEDULED. The write response exposed awb, status, next_attempt, address, payment_mode, payment_link (null here), opted_out. This proves same-key replay works for the tested reschedule. It does not prove a real response-loss event or every failure path; simulate response-loss-after-commit and 429 in integration tests. No credentials or PII in this report.

A second isolated tenant verified the remaining write routes on four separate fresh synthetic shipments. All four writes and subsequent shipment reads returned HTTP 200.

| Write tested | Read-back evidence | Design implication |
|---|---|---|
| address | status NDR, ADDRESS_UPDATED event, address response includes landmark | Do not assume address update schedules delivery or closes NDR. |
| payment-mode | status NDR, payment_mode PREPAID_PENDING, payment_link nonempty in write response, PAYMENT_LINK_SENT event | Payment is pending; preserve link receipt securely, no paid claim. |
| rto | status RTO_CONFIRMED, RTO_CONFIRMED event | Mark return only after verified confirmation. |
| opt-out | status NDR, opted_out=true, CUSTOMER_OPTED_OUT event | Opt-out is independent of shipment status; enforce contact-level suppression locally. |

No webhook registration was made. No artificial 429 or injected transport loss was induced against the hosted sandbox. Actual random 500/429 behavior, terminal-page traversal and replay for other writes remain tests for Phase 2; the official docs confirm their contracts.

## 2. Five-day architecture and trade-offs
Proposed stack: FastAPI/Pydantic, HTTPX async client, PostgreSQL (SQLAlchemy/Alembic), React/TypeScript with Tailwind, Docker Compose, pytest. Lightweight polling workers and database-backed jobs; no Kafka/Redis requirement for MVP. SSE or 3–5 second UI polling for live ops. Single API/worker deployment initially, database locks ensure safety if workers multiply. Use an optional multilingual LLM for typed intent extraction on masked inputs; deterministic policies and multilingual rule/template fallbacks so the demo/test hooks work without a model API key. No model-issued HTTP calls. Original chat design, not an exact copy of WhatsApp.

```
TMS poller / optional webhook -> deduped NDR inbox -> orchestrator
                                      |                  |
                               PostgreSQL         customer web chat
                                      |                  |
                     ops console / takeover <---- message state
                                      |
                         confirmed action outbox -> TMS client
                                      |
                         reconcile shipment -> timeline + metrics
```

**Scope:** web chat is the pilot channel, not real WhatsApp delivery; no outbound SMS/calls to pack customers. Real channel and real final-delivery event integration require client provisioning. Focus on all M1–M6 before G1/G2 or voice.

## 3. Persistence and reliable integration
Suggested tables (all tenant-scoped):
- tenants(id, key_fingerprint, encrypted credential ref, brand policy); ndrs(tenant_id, ndr_id unique per tenant, awb, source timestamp, reason, status, minimal customer context); shipment identity is tenant+AWB.
- conversations(id UUID, ndr_id, language, state, pending_action, version, created/updated timestamps, reminder_due_at, reminder_sent_at, resolved_at, owner); unique tenant+NDR; replay existing conversation instead of duplicate outreach.
- messages(conversation_id, direction, safe display and encrypted raw if necessary, message ID, timestamps); timeline(shipment, event_type, actor, safe metadata, timestamp, external event fingerprint); append only.
- actions(action_id UUID, conversation_id, canonical payload, immutable idem key, status pending/unknown/succeeded/rejected, attempt count, receipt, retry due); unique logical action/version; transactional outbox.
- opt_outs(tenant_id, HMAC-normalized phone, timestamp; unique); brands(configured languages, tone, allowed actions); cost_events(model/channel/ops cost, currency, timestamp).

Poll open NDRs every five minutes (configurable); fetch next_page until null with bounded page count and cycle detection. Limit 30/minute per key across ALL reads, writes, retries and polling; initially use ≤25/minute with 5/minute headroom, foreground confirmed writes/STOP priority. For 2,000 records, 40 page reads take at least ~80 seconds at theoretical 30/min and ~96 seconds at 25/min, plus latency/retries. Persist checkpoints and occasionally rescan page 1 onward: mutations between offset pages can skip records. Polling is reconciliation even with webhook. Avoid one shipment GET per backfilled NDR; use feed data then read shipment when needed. Track lag/age >30 minutes. For multiple workers use a database-coordinated per-key token/rolling-window limiter (not independent in-memory limits).

Retry GET and same-key POST only for 429, timeout/transient network, 5xx. Honor Retry-After seconds/date; exponential bounded backoff + full jitter, deadline/attempt cap; 400/401/403/404/422 are non-transient unless explicitly reconciled. Never blindly retry tenant creation (no idempotency guarantee). Rate-limit retries too; record safe request metadata without body/key/URL PII.

**Write sequence:** validate confirmed intent and brand permission, lock conversation row, ensure no STOP/takeover/conflicting action; persist immutable action/body/key before sending. Key derived from tenant + NDR + action UUID, not timestamp or retry count. Mark in flight; release transaction during I/O but prevent competing writes with claimed job/fencing. On lost response, set UNKNOWN and GET shipment; compare exact expected state/date/slot/address/payment/opt-out/timeline. If not confirmed, replay exact same body/key; never mint new key for retry. If matching effect exists, reconcile and mark succeeded transactionally. If payment link was lost and GET doesn't expose it, replay same key to recover receipt before claiming link available. If unresolvable within budget, escalate, no success message. Keep no-double-book invariant even after restart. Use same stable key for opt-out. Write local terminal event once and merge TMS timeline without duplicates. Distinguish local safe closure, human escalation, confirmed RTO and successful rescue action; actual delivery is separate.

## 4. Agent state and safety
States: NEW -> WAITING_CUSTOMER -> COLLECTING -> AWAITING_CONFIRMATION -> EXECUTING -> RESOLVED; alternative NEEDS_HUMAN, CLOSED, OPTED_OUT. A confirmed failed write goes to RETRY_PENDING/NEEDS_HUMAN, not RESOLVED. Persist pending action across turns. Messages may revise details before confirmation, invalidating previous confirmation. Validate prior to confirmation and again before commit; bind exact payload/version. Never execute multiple conflicting terminal actions. If customers request multiple fixes, ask which to handle first and confirm each compatible action; coordinate state with the TMS status before any subsequent write.

Priority: explicit STOP > policy/safety > human ownership > confirmation/pending clarification > intent classification. STOP suppression commits locally at once, cancel reminders; allow one localized acknowledgement, request TMS opt-out asynchronously/retry if necessary; all future outbound routes, including human messages, blocked for same tenant/contact. Customer-facing text should not claim remote opt-out confirmed before success. Abuse closes politely without RTO; off-topic redirects; no refund, discount, free delivery, guaranteed courier timing or successful payment claims. Escalate unresolved ambiguity and low confidence.

Intent extraction schema: intent enum (reattempt,address_update,prepaid,rto,opt_out,abuse,off_topic,unauthorized_promise,confirm,deny,unknown); language enum (en,hi,hinglish,ta); day/date/slot; masked slot references; confidence/clarification flag. Preserve language choice and switch with observed script; template all opening/clarification/confirmation/success/STOP/refusal in four languages including native scripts. LLM sees only allowlisted context and local masked tokens; redact names, phone, email, full address, landmark, pin if not needed, AWB and credentials; raw address extraction and pin/landmark parsing happen locally; if local extraction uncertain, ask components separately or escalate. Avoid logging message text or TMS response bodies. Sanitize existing history before prompt construction; no free-form model tool execution; fail closed on uncertain PII. Encrypt necessary raw data, restrict ops by auth/role and tenant, no raw dataset in public repo.

Date rules: Asia/Kolkata current calendar date, today..+3, no Sunday, slots enum; translate colloquial times only with clear meaning and reconfirm absolute date. Address: require house/flat number + street/locality + landmark + six-digit pin; check serviceability endpoint (both valid and serviceable), retain corrected fields and confirm; use current city unless explicitly changed. Prepaid: show link from TMS only, no payment confirmation; return: explicit customer confirmation/insistence and verified write. Reminder: one after 30 min from initial outreach if no response, then after another 30 min escalate; DB job claim and unique reminder record; recheck opt-out and ownership before sending. These intervals are provisional ops choices.

## 5. Evaluation API contracts (exact)
Enable only when `ENABLE_EVAL_HOOKS=true` (disabled by default, 404 otherwise). Do not require extra body fields or headers for evaluator. Endpoint key is secret, never returned/logged; maintain encrypted key per conversation with tenant isolation, fingerprint for limiter. Public production ops routes separately authenticated. Limit body sizes and request abuse; ensure evaluation deployment can accept externally supplied tenant keys.

```http
POST /api/eval/conversations
Content-Type: application/json

{"awb":"<sandbox shipment AWB>","tms_api_key":"<sandbox key>"}
```
GET /v1/ndr?awb=<encoded> with supplied key; select matching NDR, check current shipment/opt-out state if needed. Do not use offline dataset fallback or default tenant. Create/reuse conversation and return actual localized opening after persisted state. Response:
```json
{"conversation_id":"<id>","messages":[{"text":"<agent greeting>"}]}
```
```http
POST /api/eval/conversations/{id}/messages
Content-Type: application/json

{"text":"<customer message>"}
```
Process the exact same orchestrator as UI, lock/serialize per conversation. Respect duplicate confirmations; await required TMS write and verification before response (return appropriately pending/escalation if bounded retries fail). Return exactly `{"messages":[{"text":"..."}]}`; `messages: []` allowed for suppressed/closed conversations. Unknown id 404; invalid inputs validation errors; no raw credentials or internal exceptions. Test HTTP routes with env both true and false.

## 6. Ops console and channel
- Original WhatsApp-style customer web chat: opaque invite/conversation ID, mobile responsive, clear automation identity, language selector, message delivery status, localized confirmations, disabled input/send as appropriate after opting out.
- Ops dashboard: authenticated masked shipment list with AWB/reference, reason, brand, language, state, age/priority/status, search and filters; conversation transcript and per-shipment merged timeline, explicit human takeover and return-to-agent controls, safe manual response. Human actions pass same validators and may not bypass STOP. Display retry/pending states, not fake success.
- Metrics: unique contacted (outreach successfully available in pilot channel), replies, resolved decisions, action-rescued (successfully written reattempt/address/prepaid request), actual rescued/delivered separately when available; rescued % = action-rescued / eligible contacted distinct NDR shipments; show denominator. RTO, median time to resolve, time to first contact, unresolved/escalations, write errors, estimated costs per action-rescue vs verified cost per delivered rescue. Clarify whether actual delivery is available from TMS; never claim confirmed delivered based solely on a reschedule.

## 7. Work plan and acceptance gates
| Day | Deliverable | Gate |
|---|---|---|
| 1 | Discovery, full dataset analysis, documented live contract; new public repo scaffold once starting implementation | M1 ≤2 pages; no PII; API docs/probe; exact hooks preserved |
| 2 | FastAPI + PostgreSQL migrations, TMS client, polling, action ledger, timeline | M2/M4: page traversal, retry/429 tests, duplicate writes, restart/response-loss reconciliation |
| 3 | State machine, 4-language extraction/templates, policy checks, reminders and eval hooks | M3/M6: structured confirmations, malformed/unserved pin, STOP, abuse, conditional offers, no-write on ambiguity |
| 4 | Web chat, ops UI, takeover/auth, real metrics, feature flag | M5: filter/live updates, human takeover blocks agent, timeline accurate; end-to-end confirmed TMS action |
| 5 | Replay 300 cases; Docker deploy with persistent DB, public GitHub, smoke evaluator from deployed URL, docs/demo | G1 accuracy + cost report, engineering tests. G2 brand config and script/pin bonuses if stable; optional voice only if consent/provider available |

Test suite: unit date and locale, pin validation, confirmation and consent, intent safety, prompt redaction, reminder dedupe; integration HTTP mock 429/5xx, lost successful response, identical replay, concurrent messages, tenant isolation, restart, closed NDR and pagination shifts; E2E all exact hooks, 4 scripts, human takeover, STOP across shipments. Evaluate unseen paraphrases, not just template memorization. No accuracy claims before running harness. Cost = actual model/token and channel costs + allocated ops/infrastructure divided by verified rescued shipments; provisional cost per successful action also report. Week-one instrument targets in discovery.

Deployment: Docker Compose local; deploy a persistent DB + single service/worker to chosen container platform, HTTPS, health/readiness endpoints, redacted structured logs, env example for DATABASE_URL, ENABLE_EVAL_HOOKS, TMS_BASE_URL (server-only), optional default TMS key for ops polling, secret encryption key, optional model provider. GitHub repository **public and created after brief unlock**; commit source, docs, tests, example config only; ignore .env, private pilot pack, data, logs, DB dumps. Run public repo secret scan. Verify remote URL, deployed API, and restart behavior before submission. No public repository or deployment created during this discovery-only phase.

Walkthrough trade-off: a wrong reschedule is an incident. Acknowledge, pause automation for affected shipment, check customer confirmation and TMS timeline, hand to ops for approved correction (no undocumented cancel path), communicate truthfully, investigate and add regression tests. Never suppress evidence. Five-day priority is verified safe writes and agent coverage, not voice or production channel acquisition.
