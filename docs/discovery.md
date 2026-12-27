# Dellivery NDR Rescue | Discovery note

**Placement:** Five-day build; four-week pilot. **Sources:** Pilot pack v1.1 client brief, kickoff transcript, 2,000 NDRs, 300 labeled chats; official TMS sandbox documentation (22 December 2026).

## Users and current process
- Ritu (last-mile operations head): lower returns, measure rescue economics and rollout quality.
- Fatima and the 40-person NDR desk: spreadsheet-driven calls, about 35% reached, often after return marking; need a prioritized queue, conversation history and takeover.
- Customers: receive clear, respectful outreach in English, Hindi, Hinglish or Tamil, correct delivery problems or decline.
- Karan/TMS engineer and couriers: reliable, accurate write-back visible on next run; no duplicate bookings.
- D2C brands: reduce two-way freight costs (₹150–200 per RTO) without unauthorized promises.

About 18% of COD shipments fail on the first attempt. The pilot pack is entirely COD; 757 unreachable and 462 address issues account for 60.95% of records. Preferred language is missing on 613 records. Do not assume a failed delivery warrants return.

## Success and week-one measurement
| Metric | Baseline / target | Definition |
|---|---|---|
| RTO rate | 31% to below 24% in 4 weeks | Actual RTOs / eligible pilot NDR shipments with final outcomes; validate baseline denominator with Ritu. |
| Re-attempt success | Above 70% | Delivered shipments / shipments with completed re-attempts. |
| Resolution time | Median under 2 hours | NDR creation (or attempt timestamp proxy) to confirmed terminal decision. |
| Outreach | Within 30 minutes | Eligible NDRs receiving first contact within SLA / eligible NDRs. Track replies separately from outbound sends. |
| Rescue cost | Prefer ≤₹10 | Attributable model, channel and operational costs / verified rescued shipments. |

Week one: report by brand, language and reason; measure reply rate, pending/aged cases, takeover, opt-outs, TMS errors, duplicate bookings (target zero) and incorrect writes. Distinguish confirmed rescue actions from eventual delivered outcomes; compare with matched historical or controlled baseline. Estimate gross avoided RTO costs only from incremental delivered rescues.

## Scope for Friday
Poll paginated NDRs (webhook optional), deduplicate by tenant/NDR ID, launch original WhatsApp-style web chat, adapt language, collect and confirm slot/address/prepaid/return outcomes, verify write-back, maintain timeline and ops queue with filters, metrics and human takeover. Also support one reminder then escalation, polite closure on abuse, off-topic redirection, and persistent STOP. Include exact flag-gated evaluation endpoints and replay all 300 labeled cases. Configure allowed actions, tone and languages if core is stable.

Non-scope: production WhatsApp onboarding, actual payment collection, refund/discount/free-delivery decisions, routing or parcel tracking outside NDRs, automatic return for silence, real outbound calling without consent and a provider. Voice is optional only after core is proven.

## Risks and decisions
- Slow TMS (30 requests/min/key, intermittent 500s, dropped webhook): shared per-key limiter, bounded retries with jitter, paging reconciliation, persisted stable Idempotency-Key for writes and read verification. Never send success until confirmed.
- Invalid/ambiguous details: IST dates today through +3 days, no Sundays; morning/afternoon/evening only; require house/flat number, landmark, six-digit serviceable pincode; reconfirm corrections. Prepaid is a TMS payment-link request, not completed payment.
- Safety and privacy: keep raw PII/credentials private; mask before any third-party AI call/log, enforce brand rules, STOP opt-out before any more outbound messages (one confirmation only), no unauthorized promises. Human takeover pauses agent/reminders.
- Clarify with ops before production: reminder cadence, opt-out identity scope, data retention, access control, final-delivery feed and accounting denominator. Pilot design proposes reminder after 30 minutes and escalation 30 minutes later; configurable, not client-mandated.
