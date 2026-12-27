# Technical implementation

## Runtime and boundaries

The final implementation uses Java 21 target and Spring Boot 4 with MySQL 8,
Flyway V1–V5, Maven, server-served HTML/JS/CSS, and a single API/worker instance.
The Java implementation replaced the initial Python proposal during build.

1. Poll the TMS default tenant, following pages and deduplicating NDRs by
   shipment + external event identifier. The ops queue shows only that tenant.
2. Start a reason-specific conversation, using detected/preferred language
   (English, Hindi, Hinglish, Tamil). The shipment and conversation rows have
   tenant linkage. The local web channel is used instead of live WhatsApp.
3. The deterministic analyzer recognizes intent and extracts dates, slots,
   addresses and landmarks locally. State and pending details persist in
   encrypted conversation context. Validate date in IST and pincode in TMS.
   Require an explicit confirmation before changing a shipment.
4. Queue the outcome in writeback_operations with a stable idempotency key.
   The worker takes locks, checks current remote eligibility, applies/reconciles
   the operation, and verifies exact target fields in the TMS before announcing
   success. Retry 429/5xx/network failures with backoff and shared per-key rate
   control; a lost successful response is reconciled or replayed idempotently.
5. Keep masked messages, action audit logs, operation status and TMS timeline.
   The ops view retrieves the latest 500 local events and an on-demand TMS read.
   Authenticated operators can explicitly view a private transcript with auditing
   and take over the conversation when no write-back is pending.
6. Reminder worker: one reminder when due (30 minutes default), then escalate to
   humans after another 30 minutes, configurable. Never RTO for no reply.
   STOP suppresses future agent/operator messages for the shipment locally
   immediately; the opt-out is then verified in the TMS.

## Deployment posture

One replica for shared in-process per-key limiting and a persistent MySQL
database. TLS at the hosting provider; operations token and encrypted-data key
remain environment secrets. Enable the specified eval endpoints only during
grading; local test endpoints remain disabled. Do not enable cross-tenant access.
Polling and write-back worker are scheduled; background chat is asynchronous
and evaluator messages synchronously process confirmed writes.

## Metrics and week-one tradeoffs

Dashboard contact = a started conversation, not a delivered WhatsApp receipt.
Resolved includes closed decisions; rescue action rate = verified reattempt,
address update or prepaid-pending actions per contacted conversation. A prepaid
link is not a paid order. RTO confirmed/opt-out/abuse are not rescued. Actual
delivered rescue requires final delivery events. Report true RTO reduction,
reattempt success, contact and reply rates, resolution time, incorrect writes,
opt-outs, duplicate bookings, human load and all-in cost during the pilot.
Measure relative to a matched baseline; 100% supplied-data replay is not proof
of production performance.

## Further work

Brand-specific configurable policies are not wired end-to-end. Outbound voice,
actual WhatsApp delivery, third-party LLM inference, real-world identity/consent
management, and actual cost per successfully delivered rescue remain outside
the tested implementation.