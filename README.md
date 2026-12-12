# Autonomous Income Company (AIC)

AIC is a policy-controlled workspace for discovering, qualifying and managing legitimate software-service opportunities. Its local MVP includes an automated Scout that checks Remotive's public remote-job API every six hours, filters technical listings against the owner skill profile with title-aware role matching, removes duplicate links and stores attributed leads for owner review. It also supports AI-assisted fit/risk screening when an LLM provider is configured, proposal drafts, owner-reviewed research and verification, delivery projects, task tracking and manual financial records.

The first Scout phase covers public job-board APIs only. It does not crawl marketplaces, submit applications, execute paid tasks or guarantee income.

## Current MVP capabilities

- One-time owner setup with password + TOTP authenticator MFA.
- HttpOnly, SameSite=Strict owner session cookie, BCrypt password hashes and login attempt throttling.
- Spring Boot Core, PostgreSQL migrations and a priority-aware PostgreSQL task queue with atomic claims, worker leases, heartbeats, execution deadlines, retry/backoff, recovery, cancellation, attempt history and a recoverable DLQ. Redis is provisioned in Compose for future coordination/cache use, but is not currently used by task dispatch.
- Python FastAPI Agent Runtime with LangGraph workflows.
- Optional OpenAI-compatible Chat Completions provider; deterministic demo analysis when no provider credentials are configured.
- Scheduled opportunity discovery through Remotive's public API, with original listing links, source attribution and canonical URL deduplication. Arbeitnow is disabled by default pending clear commercial-use permission.
- Technical-skill matching and risk/fit screening; semantic AI ranking is used when an LLM key and model are configured, otherwise the result is explicitly marked Demo.
- Optional manual opportunity intake, AI fit/risk analysis and proposal draft generation.
- Research report, payout-evidence, eligibility, terms and zero-capital verification gates.
- Controlled scope/POC/dry-run test recording.
- Owner approval before opportunity conversion into a client project.
- Project delivery tasks and status tracking.
- Income/expense records and BigDecimal profit calculation; currencies remain separate.
- Email notification outbox and scheduled daily operations report.
- Central Agent Registry with 11 specialist definitions, versioned schemas, workflow configuration, permission profiles, tool allowlists, concurrency/time/token limits and status.
- Core-owned Agent Orchestrator with versioned structured messages, correlation IDs, idempotency, persistent task linkage and auditable processing state.
- Distinct deterministic Python specialist workflows for CEO planning, opportunity discovery planning, research synthesis, evidence verification, strategy scoring, engineering planning, marketing drafts, finance analysis, learning and security review. These are foundation workflows, not full autonomous business agents.
- Persistent agent memory with private/shared visibility, six memory categories, PostgreSQL full-text relevance retrieval, owner isolation and expiry cleanup.
- Permission-filtered Tool Registry with JSON input/output schemas, risk levels, required grants, execution timeouts and audited invocations. Enabled executors are limited to memory search/store and opportunity read.
- Execution Agent remains disabled. Finance summary and task creation tools are registered as planned, not executable.
- Agent performance metrics and owner-decided optimization recommendations.
- Engineering issue register and safe change/test-plan drafts.
- Watch-only EVM wallet configuration and native-coin incoming transaction indexing.
- Docker Compose local deployment.

## Important boundaries

1. Keep AIC_DEMO_MODE=true and AIC_EXECUTION_ENABLED=false.
2. Scout reads Remotive's public API, keeps provider attribution and the original source link, and enforces a six-hour scan cooldown (at most four reads per day). Arbeitnow is disabled until commercial-use permission is clear. This is API-based discovery, not marketplace scraping. Do not add a source or automate account interaction without reviewing its terms first.
3. Proposals are drafts. The owner reviews and submits them through the marketplace manually.
4. No agent can bypass KYC, CAPTCHA, country restrictions, rate limits, anti-fraud controls or platform terms.
5. The research/verification/test forms record owner-checked evidence. They are not an independent legal certification.
6. No seed phrase, private key or keystore is accepted. Wallet monitoring is read-only.
7. The current EVM indexer tracks native coin transfers only. ERC-20 USDT/USDC event indexing is not yet implemented.
8. The Scout can collect and keyword-screen Remotive listings without an LLM. Semantic AI ranking requires both `LLM_API_KEY` and `LLM_DEFAULT_MODEL`; email and wallet integrations also require their respective provider settings.
9. The local Git repository is connected to GitHub. Engineering does not yet have a GitHub App integration, so it cannot automatically create branches, commits or PRs through the dashboard.
10. The MVP is not production hardened or deployed to the Gardo VPS. A reverse proxy/TLS, off-host encrypted backups, CSRF/session revocation, complete service-to-service authentication for legacy Runtime routes, full observability and production security review remain required.
11. Specialist agent execution is routed through Core and its permission gate. The Execution Agent is disabled; no agent has unrestricted filesystem, shell, wallet or payment access.

## Architecture

- Web: Next.js 15.5.29 + React 19.0.1 + TypeScript.
- Core API: Java 21 + Spring Boot 3.4.
- Agent Runtime: Python 3.12 + FastAPI + LangGraph.
- Database: PostgreSQL 17.
- Task queue: PostgreSQL 17 with `FOR UPDATE SKIP LOCKED`, priority, per-agent concurrency limits, worker leases, heartbeats, execution deadlines, durable attempts, restart recovery, cancellation and DLQ. The existing scheduled poller remains active. Redis 7 is provisioned in Compose but is not currently used by task dispatch. Transactional Outbox + Redis Streams is deferred by ADR-0009 until measured scale justifies it.
- Agent foundation: PostgreSQL-backed Agent Registry, structured-message Orchestrator, distinct Python workflow handlers, scoped persistent memory and a permission/risk-gated Tool Registry.
- Runtime trust: structured agent execution requires the Core-to-Runtime shared token in production. Legacy analysis/scout Runtime routes still rely on private network isolation and remain a security-hardening item.
- Operations: graceful shutdown, bounded Hikari connection timeouts, JSON structured console logs, PostgreSQL/Agent Runtime readiness checks, local/production Spring profiles, Compose service dependencies, health checks, CPU/memory limits and bounded container logs.
- Browser automation: not active in this MVP.
- Blockchain: EVM JSON-RPC, watch-only.
- Notifications: SMTP outbox; email only, no Telegram.
- Deployment: Docker Compose.

## Local startup

Requirements: Docker Engine + Compose v2, JDK 21, Maven 3.9+.

~~~bash
cd /home/elvis/IdeaProjects/autonomous-income-company
chmod 600 .env
mvn -B -DskipTests package -f apps/aic-core/pom.xml
docker compose config
docker compose up --build -d
docker compose ps
~~~

Local URLs:
- Dashboard: http://localhost:3001
- Core health: http://localhost:8082/actuator/health
- Task attempts: `GET /api/v1/tasks/{id}/attempts` (owner session)
- Unresolved dead letters: `GET /api/v1/tasks/dead-letters` (owner session)
- Cancel task: `POST /api/v1/tasks/{id}/cancel` (owner session)
- Retry dead letter: `POST /api/v1/tasks/{id}/retry` (owner session)
- Agent Registry: `GET /api/v1/agent-registry` (owner session)
- Submit specialist message: `POST /api/v1/agent-registry/{agentKey}/messages` (owner session)
- Search agent memory: `GET /api/v1/agent-registry/{agentKey}/memory?query=...` (owner session)
- Invoke permitted tool: `POST /api/v1/agent-registry/{agentKey}/tools/{toolKey}` (owner session)
- Owner setup/login status: http://localhost:8082/api/v1/auth/status
- Core system status (authenticated): http://localhost:8082/api/v1/system/status
- Agent Runtime health: http://localhost:8001/health
- Agent Runtime OpenAPI: http://localhost:8001/docs

The Docker ports are bound to 127.0.0.1. PostgreSQL and Redis are not publicly exposed. For production, set a high-entropy `AIC_AGENT_RUNTIME_TOKEN` shared by Core and Agent Runtime; structured agent execution fails closed when `AIC_ENV=production` and the token is missing.

## First owner setup

1. Open http://localhost:3001.
2. On the first visit, choose a unique owner email and a password of at least 14 characters.
3. AIC displays a QR code for the TOTP authenticator enrollment. In Google Authenticator, tap `+` → `Scan a QR code` and scan it from the screen.
4. If scanning is unavailable, choose manual setup and enter the displayed secret key. Keep the setup page open until the account appears in your authenticator.
5. Sign in using the password and the current six-digit authenticator code.
6. The QR code and secret are displayed only during this one-time setup session. Do not put the secret in chat or source control.

The TOTP enrollment URI is rendered as a scannable QR code for Google Authenticator; manual secret entry is available as a fallback. The TOTP secret is encrypted at rest using AES-GCM. The encryption key must remain stable: changing AIC_ENCRYPTION_KEY after enrollment will make the stored TOTP secret unreadable. For production, configure a strong random AIC_ENCRYPTION_KEY and AIC_SESSION_SECRET before creating the owner account. The local development fallback is not appropriate for Production.

## Automated opportunity discovery

- The Scout starts one minute after Core starts and then runs every six hours. Manual scans use the same six-hour cooldown. Remotive advises a maximum of four API reads per day; its public API listings may be delayed by 24 hours.
- Active source: [Remotive public jobs API](https://remotive.com). Only remote technical matches are retained; every card links back to Remotive and identifies it as the source. Arbeitnow is disabled by default because its general terms restrict commercial use; enable it only after getting clear permission.
- The default owner country is `IR` and is configurable with `AIC_SCOUT_COUNTRY_CODE`. The default skill profile reflects backend Java/Spring, React/Next.js, Node/NestJS, databases, Docker, WordPress, automation and Web3. Override it with `AIC_SCOUT_PROFILE_SKILLS`.
- New source records are deduplicated by both provider ID and canonical source URL, then stored as `ANALYZED`. The Scout records each run, source health, number seen/new/duplicate/rejected, and sends a count-only email notification when a new lead is stored and owner email is configured. The first scheduled run (2026-12-12) fetched 13 Remotive listings and stored 3 skill-matched leads; country eligibility remained UNKNOWN for all three. Listing details stay in the private dashboard.
- With `LLM_API_KEY` and `LLM_DEFAULT_MODEL`, the runtime asks the configured model to assess relevance, risk and explicit country eligibility. Without both settings, it uses transparent keyword screening and marks the run `DEMO`; do not interpret those scores as semantic AI research. Country eligibility remains `UNKNOWN` unless the original listing explicitly confirms it.
- Public listings do not prove that the owner can legally or practically work for the client. Official terms, payment method, platform fees, payout evidence and client legitimacy still require verification before approval.

## Opportunity-to-income workflow

1. Open Opportunities and review leads collected by the Scout. Manual intake remains optional.
2. Review the original listing and its source. AIC stores the listing and its screening result.
3. Review fit, complexity, risk, estimated hours and clarifying questions.
4. Draft a proposal. It remains an editable draft; AIC does not send it.
5. Fill Research with official terms and payout-evidence links, eligible country, payment method, automation policy, required capital and notes.
6. Fill Verification only after reviewing the evidence. Verification fails unless independent payout evidence, official terms URL, eligible country, terms review, zero required capital and risk score <=40 are present.
7. Record a controlled test (scope review, sandbox POC, dry-run or payment-flow review). This is a review record, not a real paid execution.
8. Once status is TESTED, request owner acceptance.
9. Review the approval in Approvals. Only after owner approval can the opportunity convert to a delivery project.
10. Manage milestones/tasks under Projects and enter actual client payments and costs under Finance.

## LLM setup (recommended for semantic Scout ranking)

The Scout can collect and keyword-filter public listings without an LLM. To activate semantic AI assessment and ranking, the runtime accepts an OpenAI-compatible Chat Completions API.

Set in .env:
- LLM_API_BASE_URL
- LLM_API_KEY
- LLM_DEFAULT_MODEL
- LLM_TIMEOUT_SECONDS

Then rebuild/recreate the runtime:

~~~bash
docker compose up -d --build agent-runtime
~~~

When the key or model is missing, deterministic demo analysis is used. Do not assume demo scores are market-verified facts. LLM request/token cost enforcement and provider-specific price reconciliation still need completion before sustained production use.

## Email setup (optional)

Set SMTP_HOST, SMTP_PORT, SMTP_USERNAME, SMTP_PASSWORD, EMAIL_FROM_ADDRESS, OWNER_NOTIFICATION_EMAIL and ALERT_EMAIL_ENABLED=true.

Then rebuild/recreate Core:

~~~bash
docker compose up -d --build core-api
~~~

If mail is not configured, notification records remain in WAITING_CONFIG; no successful delivery is claimed. Email is the only notification channel.

## Watch-only wallet (optional)

- Configure a public EVM address in Treasury.
- Set one matching EVM RPC URL in EVM_RPC_URLS.
- Set BLOCKCHAIN_ENABLED=true.
- Choose the matching chainId, network and native asset symbol in the UI.
- The RPC chain ID is checked before scanning.

AIC never asks for signing keys and cannot transfer funds. Current indexing covers native coin transfers; USDT/USDC ERC-20 indexing is not yet active. Do not treat an un-attributed wallet transfer as proven income from a specific opportunity.

## Tests

Core tests (with the project local DB variables):

~~~bash
set -a
. ./.env
set +a
SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:${POSTGRES_PORT}/${POSTGRES_DB}" \
SPRING_DATASOURCE_USERNAME="$POSTGRES_USER" \
SPRING_DATASOURCE_PASSWORD="$POSTGRES_PASSWORD" \
mvn -B verify -f apps/aic-core/pom.xml
~~~

Agent Runtime tests:

~~~bash
cd apps/aic-agent-runtime
python -m venv .venv
. .venv/bin/activate
pip install -e '.[dev]'
pytest -q
~~~

Web build/typecheck:

~~~bash
cd apps/aic-web
npm install
npm run typecheck
npm run build
~~~

## Backup and restore

Set BACKUP_DIRECTORY to a secure path before using:

~~~bash
./infra/scripts/backup-postgres.sh
./infra/scripts/restore-postgres.sh /path/to/backup.dump
~~~

The current backup script does not itself encrypt the dump or transfer it off-host. Do not treat backup readiness as complete until encryption, off-host storage, retention and restore drills are configured.

## Roadmap not yet complete

- More source connectors beyond Remotive, including permitted freelance, bounty and service marketplaces.
- Dedicated Research and Verification agents with provenance checks, source-policy tracking and external terms/payment evidence integrations.
- Transactional Outbox + Redis Streams consumer groups (deferred; current task queue already has PostgreSQL leases, DLQ and crash recovery).
- Real per-agent permission profiles, server-enforced budgets, global/token/cost accounting and tool registry.
- More complete income/execution connectors with connector-specific contract tests and risk controls.
- ERC-20 indexer, token registry verification, reorg/finality handling and price-source integration.
- GitHub App integration, sandboxed code modification, CI scans and PR automation.
- Production reverse proxy/TLS, resource limits, Prometheus/Grafana, off-host encrypted backup and operational hardening.
- Production compliance and security review.

AIC's financial success is measured by realized, withdrawable money after all costs. The $10/day target is not guaranteed.
