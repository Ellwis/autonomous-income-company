# Autonomous Income Company (AIC)

AIC is a policy-controlled workspace for finding, qualifying and managing legitimate software-service opportunities. The current local release is an MVP income workflow in Demo Mode. It supports manually sourced client opportunities, AI-assisted analysis and proposal drafting, owner-reviewed research and verification, delivery projects, task tracking and manual financial records.

It does not claim autonomous marketplace scraping, automatic proposal submission, or guaranteed income.

## Current MVP capabilities

- One-time owner setup with password + TOTP authenticator MFA.
- HttpOnly, SameSite=Strict owner session cookie, BCrypt password hashes and login attempt throttling.
- Spring Boot Core, PostgreSQL migrations and Redis-backed short-lived task locks.
- Python FastAPI Agent Runtime with LangGraph workflows.
- Optional OpenAI-compatible Chat Completions provider; deterministic demo analysis when no provider credentials are configured.
- Manual opportunity intake, AI fit/risk analysis and proposal draft generation.
- Research report, payout-evidence, eligibility, terms and zero-capital verification gates.
- Controlled scope/POC/dry-run test recording.
- Owner approval before opportunity conversion into a client project.
- Project delivery tasks and status tracking.
- Income/expense records and BigDecimal profit calculation; currencies remain separate.
- Email notification outbox and scheduled daily operations report.
- Agent registry, task history, performance metrics and owner-decided optimization recommendations.
- Engineering issue register and safe change/test-plan drafts.
- Watch-only EVM wallet configuration and native-coin incoming transaction indexing.
- Docker Compose local deployment.

## Important boundaries

1. Keep AIC_DEMO_MODE=true and AIC_EXECUTION_ENABLED=false.
2. Marketplace opportunities are manually entered or imported from sources whose terms permit it. Do not scrape platforms or automate account interaction without explicit authorization under their rules.
3. Proposals are drafts. The owner reviews and submits them through the marketplace manually.
4. No agent can bypass KYC, CAPTCHA, country restrictions, rate limits, anti-fraud controls or platform terms.
5. The research/verification/test forms record owner-checked evidence. They are not an independent legal certification.
6. No seed phrase, private key or keystore is accepted. Wallet monitoring is read-only.
7. The current EVM indexer tracks native coin transfers only. ERC-20 USDT/USDC event indexing is not yet implemented.
8. SMTP, LLM and RPC integrations remain inactive until the owner configures real provider credentials.
9. GitHub operations are not active: this local project has no .git repository and no GitHub App credentials. Engineering can register issues and draft plans but does not commit, push, merge or deploy.
10. The MVP is not production hardened or deployed to the Gardo VPS. A reverse proxy/TLS, off-host encrypted backups, stronger audit coverage, full observability and production security review remain required.

## Architecture

- Web: Next.js 15 + React 19 + TypeScript.
- Core API: Java 21 + Spring Boot 3.4.
- Agent Runtime: Python 3.12 + FastAPI + LangGraph.
- Database: PostgreSQL 17.
- Queue/coordination: Redis 7. Scheduled DB polling is currently used for task dispatch; a complete Transactional Outbox/Redis Streams implementation remains future work.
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
- Owner setup/login status: http://localhost:8082/api/v1/auth/status
- Core system status (authenticated): http://localhost:8082/api/v1/system/status
- Agent Runtime health: http://localhost:8001/health
- Agent Runtime OpenAPI: http://localhost:8001/docs

The Docker ports are bound to 127.0.0.1. PostgreSQL and Redis are not publicly exposed.

## First owner setup

1. Open http://localhost:3001.
2. On the first visit, choose a unique owner email and a password of at least 14 characters.
3. AIC displays a TOTP authenticator secret and an otpauth:// URI once.
4. Save the secret in a trusted authenticator app (Aegis, Google Authenticator, 1Password or equivalent). Do not put it in chat or source control.
5. Sign in using the password and the current six-digit authenticator code.
6. Do not refresh/close the one-time setup view until the TOTP secret is safely saved.

The TOTP secret is encrypted at rest using AES-GCM. The encryption key must remain stable: changing AIC_ENCRYPTION_KEY after enrollment will make the stored TOTP secret unreadable. For production, configure a strong random AIC_ENCRYPTION_KEY and AIC_SESSION_SECRET before creating the owner account. The local development fallback is not appropriate for Production.

## Opportunity-to-income workflow

1. Open Opportunities and paste a project brief you are allowed to use.
2. Save the opportunity. AIC queues a LangGraph analysis task.
3. Review fit, complexity, risk, estimated hours and clarifying questions.
4. Draft a proposal. It remains an editable draft; AIC does not send it.
5. Fill Research with official terms and payout-evidence links, eligible country, payment method, automation policy, required capital and notes.
6. Fill Verification only after reviewing the evidence. Verification fails unless independent payout evidence, official terms URL, eligible country, terms review, zero required capital and risk score <=40 are present.
7. Record a controlled test (scope review, sandbox POC, dry-run or payment-flow review). This is a review record, not a real paid execution.
8. Once status is TESTED, request owner acceptance.
9. Review the approval in Approvals. Only after owner approval can the opportunity convert to a delivery project.
10. Manage milestones/tasks under Projects and enter actual client payments and costs under Finance.

## LLM setup (optional)

The runtime accepts an OpenAI-compatible Chat Completions API.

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

- Full source discovery connectors, compliant marketplace data feeds and duplicate-source scoring.
- Dedicated Research and Verification agents with provenance checks and external source integrations.
- Durable DB Outbox + Redis Streams consumer groups, leases, DLQ and crash recovery.
- Real per-agent permission profiles, server-enforced budgets, global/token/cost accounting and tool registry.
- More complete income/execution connectors with connector-specific contract tests and risk controls.
- ERC-20 indexer, token registry verification, reorg/finality handling and price-source integration.
- GitHub App integration, sandboxed code modification, CI scans and PR automation.
- Production reverse proxy/TLS, resource limits, Prometheus/Grafana, off-host encrypted backup and operational hardening.
- Production compliance and security review.

AIC's financial success is measured by realized, withdrawable money after all costs. The $10/day target is not guaranteed.
