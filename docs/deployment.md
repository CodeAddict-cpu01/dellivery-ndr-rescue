# Deployment runbook

The container is intended for a managed Java/Docker application service with a
persistent MySQL 8 database and HTTPS. The Dockerfile is in `backend/`; the
Docker build context must be `backend/`. The service listens on the provider's
`PORT` (8000 default). Use one replica. The deployment profile is activated by
the Dockerfile; it never copies private local configuration into the image.

Set these environment variables using the hosting dashboard (not GitHub files):

| Name | Purpose |
|---|---|
| DB_URL | JDBC MySQL URL for the hosted database, with TLS settings appropriate to the provider |
| DB_USERNAME | Database application user |
| DB_PASSWORD | Database application password |
| APP_ENCRYPTION_KEY | Encryption secret, in the format required by the existing EncryptionService (see audit output) |
| TMS_BASE_URL | Official HTTPS sandbox base URL |
| TMS_API_KEY | Default tenant key used for ops ingestion |
| OPS_ACCESS_TOKEN | Strong random operator secret (at least 16 UTF-8 bytes) |
| EVAL_ENABLED | true only for grading; false otherwise |
| TMS_TEST_ENABLED | false; deployment profile also disables local test routes |
| NDR_POLLING_ENABLED | true for the default tenant |
| WRITEBACK_SCHEDULER_ENABLED | true |
| REMINDERS_ENABLED | true |
| OUTREACH_ENABLED | false unless deliberately testing bounded web-chat outreach |

The installer maps APP_ENCRYPTION_KEY to the configuration key discovered in
EncryptionService if possible. Review the audit result before starting the
cloud container. For a fresh cloud DB use a new valid secret; if migrating
encrypted data use its existing key and follow the agreed rotation process.

Database migrations run on startup; use a dedicated schema/user with migration
permissions. Preserve storage across app restarts. Do not copy local PII or
database dumps to the public repository. Use the provider's health check
`/actuator/health`. Confirm the HTTPS frontend and check that the ordinary
test API returns 404 (e.g. `GET /api/test/tms/connection`). Verify that ops calls
without the token are rejected (401), and enable and smoke-test the two grading
hooks with an isolated sandbox tenant. Re-run the five TMS workflows after
deployment, then check persistence after restarting the app. Keep the grading
URL live until review. The Railway sandbox deployment and five live smoke scenarios were verified on 27 December 2026.

GitHub: create a new public repository after brief unlock. Run the local
preflight audit, review every staged filename, then commit/push source,
documentation, sanitized reports and the Dockerfile. Never commit the original
ZIP, raw chats, API keys, screenshots of customer chat URLs, database dumps or
local config. If a secret appeared in earlier Git commits, rotate it and
remove the sensitive history before publishing. The basic audit checks paths
and property values but is not a complete secret scanner.

## Reviewer access during grading

Set `REVIEWER_ENABLED=true` on the sandbox application service only, redeploy, and test `/reviewer.html` in a private browser window. Verify `GET /api/reviewer/summary` returns only numerical aggregate metrics and `GET /api/ops/dashboard` remains 401 without the operator token. Keep ordinary test routes disabled. Set the health check to `/actuator/health` if the hosting service supports it.

The submission requires the same public URL through 31 January 2027. Check Railway plan, actual resource usage, funding, and database retention before submitting. The trial alone is not sufficient. Keep the service and database alive, and recheck the HTTPS URL and evaluator API after any plan transition.
