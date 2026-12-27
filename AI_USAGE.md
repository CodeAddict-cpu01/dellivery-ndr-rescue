# AI usage log

This project was developed with substantial ChatGPT assistance. This disclosure describes the development workflow, not a claim that the deployed agent uses an LLM.

| Stage | AI assistance used | Human verification performed or required |
|---|---|---|
| Discovery and planning | Interpreting the brief, mapping data, designing the service boundaries and choosing implementation milestones. | Reviewed the brief, selected Java/Spring Boot and worked through the project setup. |
| Backend implementation | Generated and revised Java service/controller/repository code, SQL migrations, PowerShell installers and workflow logic. | Ran Maven builds, created the local database, checked logs and tested API behavior. |
| Debugging and testing | Helped identify issues, propose patches, generate Maven unit tests, sandbox smoke scripts and the supplied-conversation replay harness. | Ran the tests, checked TMS results and shared failures/results for iteration. |
| Frontend | Assisted in designing and generating the operator dashboard and customer web-chat UI, including time-zone and multilingual behavior. | Opened the browser views and confirmed chat, reminder and escalation behavior. |
| Deployment | Assisted with Docker, environment configuration, Git hygiene, Railway troubleshooting and documentation. | Created the repository and Railway services, configured secrets locally/through Railway, redeployed, and ran the cloud smoke tests. |
| Submission review | Assisted with architecture and documentation, and generated a restricted reviewer access patch. | Reviewer functionality and final public deployment must be verified before submission. |

No external LLM API is called by the runtime agent. The deterministic Java agent is separate from the AI assistance used during development. The pilot replay measured model API cost of INR 0; hosting, messaging and operational costs are not included. The author should be able to explain and defend the code and its limitations and should not claim unaided authorship.