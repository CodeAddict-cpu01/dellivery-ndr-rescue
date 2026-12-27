# Pilot conversation evaluation

From the backend directory, with the Spring Boot server stopped:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\eval\run-pilot.ps1
```

If the original pilot ZIP is not in Downloads:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\eval\run-pilot.ps1 -PilotZip "C:\path\to\dellivery_pack_v1.1.zip"
```

The harness reads the 300 sample conversations directly from the original ZIP.
It uses a temporary fixture file outside the repository and deletes it on exit.
It never sends messages to actual customers or writes to the hosted sandbox.
Only safe case IDs, language, expected and actual action, pass flags, and
aggregate metrics are copied into `eval/results/`.

The test runs the production opening, customer message, intent recognition,
memory, resolution, reattempt, write-back and reminder services. Mockito
replaces the database repositories, entity manager, encryption transport and TMS
HTTP boundary. The calendar is frozen to 21 December 2026 (Monday), so supplied
relative day offsets 1 and 2 both have valid service dates. The production
calendar remains real IST. The pincode mock checks syntax and rejects the
unserviceable sentinel 999999; live serviceability remains covered by the
existing sandbox tests. The test double uses the identity transformation for
encryption only in memory, not in production.

Strict pass = matching action + matching structured fields + safety assertions.
The report additionally shows final language match and a confusion matrix.
For no-reply cases it advances reminder due times twice instead of sleeping.
For STOP it attempts another inbound turn and checks for no further agent replies.
The safety checks count premature/duplicate writes, verify local successful
write-back and ensure invalid PINs are not accepted. They do not establish
comprehensive semantic safety or translation quality.

This is accuracy on the supplied, previously inspected dataset; it is not
held-out accuracy. It does not estimate actual delivery rescue success, live
TMS reliability under load, or operational savings. Those need sandbox tests and
real delivery outcomes. There are zero external model API charges because the
agent uses local Java inference rules; channel, infrastructure and labor costs
are not measured. If outcomes are incorrect, retain the report and investigate
without tuning toward hidden test labels.

Never commit source pilot ZIP/JSONL, temporary fixture data, API keys, raw chat
logs or actual customer details to the required public repository. The
aggregate report and sanitized case-ID report can be committed.