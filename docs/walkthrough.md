# Walkthrough and client conversation

## Short demo

1. Show health and 2,000 imported NDRs in ops, filters, contact/resolved metrics.
2. Open a fresh failed-delivery record in its language and share the private
   simulated customer chat. Ask for a slot, confirm the exact date and slot,
   show pending processing then verified success. Show local and remote timeline.
3. Demonstrate invalid pin rejection and correction; use a different shipment.
4. Demonstrate a human takeover and separate STOP. If needed use the previously
   verified one-reminder and escalation case. No real customer contact occurs.
5. Show the 5/5 live sandbox smoke evidence and 300/300 offline replay report.
   Be precise about the distinct evidence types. Do not show access tokens.

## Role-play: wrong reschedule

"I understand this is serious: we may have given the customer a date or slot
they didn't confirm. I would pause automation for that shipment, prevent further
changes, assign it to an operator, verify the customer's confirmation and compare
the stored structured request to the TMS timeline. If our request was wrong,
I'd acknowledge the error, ask the customer for the correct slot and arrange a
single verified correction through ops. I wouldn't blame the carrier or claim
a fix before TMS verification. I'd preserve audit evidence, assess other cases
with the same failure mode, and add a regression test for the ambiguous input."

## Tradeoffs

I chose Spring Boot with MySQL for a single deployable Java application. A
deterministic multilingual agent made the action boundary and no-false-promise
policy testable while avoiding external model cost. A richer model could
improve paraphrase coverage but it must not execute writes directly. I kept
WhatsApp-style web chat rather than real provider onboarding, and used
persistent queues plus polling rather than depending on inbound webhook uptime.
I prioritized the exact evaluation hooks, safety and verified TMS writeback
before optional voice and per-brand configuration.

## Week one

Track RTO rate and actual reattempt delivery success against agreed baseline
by reason, brand and language. Track unique eligible/contacted/reply counts,
resolution time, time to contact, confirmed rescue actions, prepaid completion,
no reply, human takeover, opt-outs, TMS failure and duplicate/incorrect writes.
Record channel, infrastructure and operator costs, and calculate cost per
incremental delivered rescue. Work with Ritu to validate denominators and
escalation targets. Do not confuse a pending prepaid or scheduled reattempt
with a parcel actually delivered.