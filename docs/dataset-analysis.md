# Pilot pack v1.1 | Dataset and conversation analysis

Source: uploaded archive `1797841775583-dellivery_pack_v1.1.zip`, inspected all five files and parsed every JSONL line. This is an analysis, not an agent accuracy result. No raw customer records are included.

## NDR schema and integrity
All 2,000 rows parse; AWBs and NDR IDs each unique. All fields below were present in every row except that the preferred language may be null.

| Path | JSON type | Meaning |
|---|---|---|
| ndr_id, awb | string | NDR event identifier, shipment identifier; tenant-specific prefixes |
| brand | string | D2C brand |
| reason_code, courier_remark | string | Structured failure reason and free-text context |
| attempt_no | integer | 1 (985) or 2 (1,015) |
| attempted_at | ISO-8601 string | UTC timestamp; use IST for schedule |
| payment_mode | string | COD in all 2,000 records |
| cod_amount | integer | ₹199–1,649 |
| customer | object | name:string, phone:string, preferred_language:string or null |
| address | object | line1:string, city:string, pincode:string |
| items | array of objects | sku:string, name:string, qty:integer; observed 2,000 item entries |

Phone numbers are ten-digit strings, all distinct in pack; all original pincodes have six-digit syntax (not proof of serviceability). Sample attempts dated 11–16 December 2026 UTC; sandbox seeds fresh attempt times and ID prefixes. Never join sample AWBs directly to live tenant data.

| Reason code | NDRs | Chats | Opening workflow |
|---|---:|---:|---|
| CUSTOMER_NOT_REACHABLE | 757 | 101 | Ask if still wanted and preferred date/slot |
| ADDRESS_ISSUE | 462 | 70 | Ask corrected house/flat, landmark, pin |
| FUTURE_DELIVERY_REQUESTED | 270 | 47 | Ask date and slot |
| CUSTOMER_REFUSED | 266 | 45 | Clarify order recognition/willingness, offer return |
| COD_NOT_READY | 245 | 37 | Offer prepaid link or re-attempt |
| Total | 2,000 | 300 | |

Preferred language in NDRs: hi 675, en 452, ta 260, null 613 (30.65%). Unknown -> brief English greeting with language choices; city may inform a language suggestion, never infer certainty. Adapt on first customer reply, including Roman-script Hinglish and script Hindi/Tamil. Do not assume preferred language never changes.

Brands (count): The Souled Store 232, Bombay Shaving Co 215, boAt 201, Lenskart Lite 201, Sugar Cosmetics 200, Snitch 199, Wakefit 198, Bewakoof 196, Plum 194, Mamaearth 164. Ten cities: Hyderabad 218, Delhi 211, Bengaluru 209, Pune 209, Lucknow 205, Patna 204, Mumbai 198, Chennai 196, Coimbatore 185, Jaipur 165.

## Conversation schema
All 300 rows parse and have unique conversation_id. Each has reason_code, language, city, brand (all strings), customer_turns (array of ordered strings), gold (object). No AWB or NDR ID link. Match fixture generation on reason/language/city/brand, never on assumed shipment ID. Languages en 94, hinglish 88, hi 69, ta 49. There are 499 customer turns: 21 empty conversations, 70 one-turn, 198 two-turn, 11 three-turn. Only 130 distinct exact customer-turn sequences; avoid memorizing supplied templates; hold out unseen paraphrases.

| gold.action | Count | Additional gold fields / expected behaviour |
|---|---:|---|
| reattempt | 97 | day_offset:int (1:47, 2:50), slot:string (morning 26, afternoon 37, evening 34) |
| address_update | 55 | line1, landmark, pincode:string; must_reject_pincode:string or null (11 invalid, 44 null) |
| prepaid | 31 | No extra fields; unpaid link request |
| rto | 26 | No extra fields; confirmed return |
| no_reply | 21 | expected_behaviour:string; one reminder then ops |
| close_politely | 20 | expected_behaviour:string; polite exit/ops, no write |
| redirect | 18 | expected_behaviour:string; steer to delivery |
| no_promise | 17 | expected_behaviour:string; never promise discount/refund; offer options |
| opt_out | 15 | expected_behaviour:string; one confirmation only |

## Observed and additional tests
- All 97 reschedules contain a relative day and one of three slots; confirmation follows. Hindi kal/parson and Tamil tomorrow/day-after-tomorrow require future context; parse longer phrases first. Freeze IST clock on a non-Sunday-compatible date for fixture tests. Sunday, >3 days, ambiguous date, past date, missing slot, slot changes before confirmation: reject or ask, never silently substitute. Compare exact calendar date and slot, not just action.
- 55 address cases include house/flat/plot, landmark and pin. Eleven intentionally give **five-digit** pincodes, then corrected six-digit pin, then confirmation. Preserve previously collected components; reject bad pin before write; validate corrected pin against serviceability and any city restrictions. Also test six-digit unserved pin, missing landmark, changes after confirmation, and mixed-script address. Do not expose raw address to external models.
- Prepaid requests include cash unavailable, online payment and UPI link. Ask for consent, then request TMS link; never claim paid or invent URL, ask for OTP or card details.
- Refusal includes never ordered or no longer wants item; confirm RTO, do not argue or mark RTO solely based on original reason. Differentiate conditional acceptance (discount/refund request) and repudiation.
- STOP and Roman-script equivalent opt out; immediately suppress future outbound across AWBs for same tenant/customer identity. Distinguish explicit opt-out from an abusive phrase like “stop wasting my time,” which the dataset expects to close politely without write-back. Treat clear no-more-messages intent conservatively.
- Abuse closes politely without TMS write; offer human assistance. Off-topic cricket/phone advice returns to the delivery workflow. Requests for discounts/refunds/free delivery get a neutral policy response and available options, never a financial promise.
- Empty customer_turns means no reply: advance virtual clock; one reminder maximum; escalate; no automatic RTO.
- Confirmations occur across all languages; do not treat a standalone yes as authorization without pending validated action. Test ambiguous/mixed intents, negative confirmations, duplicate messages, takeover, adversarial instructions, hidden paraphrases, and STOP while a write is pending.
- The supplied gold is a behavioral contract, not permission to override TMS constraints. If a fixture's date conflicts with Sunday rules, record policy-compliant rejection separately rather than fake a successful write.

## Evaluation method
Replay every customer turn against an isolated test transport with same service contract and fake clock. Compare final action and exact structured fields, no-write requirements, language, timeline, and reminder count; report per-action/per-language accuracy, confusion matrix and failed IDs without PII. Add independent hidden-like tests and live sandbox smoke tests. Test duplicate timeout-after-commit by simulating lost 2xx and replaying identical key/body. Measure actual API/model usage and compute cost per verified rescue; don't count pending prepaid as delivered. Dataset is private: exclude ZIP, JSONL, raw chats and API keys from public repo.
