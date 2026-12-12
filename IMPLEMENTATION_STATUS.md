# AIC — Implementation Status

**Local project:** /home/elvis/IdeaProjects/autonomous-income-company  
**Release:** Local MVP implementation extension  
**Runtime mode:** Demo; external execution disabled  
**Gardo VPS:** Not deployed.

## Implemented

- First-run owner setup with one-time setup gate.
- Password authentication (BCrypt), TOTP MFA, AES-GCM encrypted TOTP secret, HttpOnly/SameSite Strict cookie and login attempt throttling.
- Spring Boot Core APIs and PostgreSQL migrations through V7.
- Mission/task records, scheduled DB task worker, atomic task claim, Redis short-lived locks, retry/backoff and idempotency request hash.
- Python FastAPI + LangGraph workflow for project analysis and proposal drafting.
- Optional OpenAI-compatible Chat Completions integration; deterministic demo fallback when the LLM key/model are absent.
- Manual opportunity intake, fit/risk/effort analysis and proposal drafts.
- Owner-entered Research evidence, payout/terms/eligibility/capital verification gates and controlled test records.
- Owner approval before opportunity conversion to a client project.
- Project delivery tasks and status tracking.
- Income/expense records and BigDecimal profit calculations; currencies are not combined.
- SMTP outbox and scheduled daily operations report.
- Agent registry, performance metrics and owner-decided optimization recommendations.
- Engineering issue register and change/test-plan drafts.
- Watch-only EVM wallet configuration and native-coin incoming transaction scanner.
- Next.js dashboard for setup/login, opportunities, research/verification/testing, proposals, approvals, projects, tasks, finance, agents, missions, optimization, engineering, wallet and email.
- Docker Compose local deployment and operational documentation.

## Current local verification

| Check | Result |
|---|---|
| Spring Core tests | **13 passed, 0 failures, 0 errors, 0 skipped** |
| Python Agent Runtime tests | **3 passed** |
| Next.js Docker production build | **Passed** |
| Docker Compose config | **Passed** |
| Core health | **HTTP 200 / UP** |
| Owner setup status | **HTTP 200 / setupRequired=true** |
| Python Runtime health | **HTTP 200 / UP / LangGraph enabled** |
| Dashboard | **HTTP 200** |
| Same-origin API proxy | **HTTP 200** |
| Anonymous protected endpoint | **HTTP 403** |
| PostgreSQL migration version | **V7** |
| .env permissions | **0600** |

Local service URLs:
- Dashboard: http://localhost:3001
- Core health: http://localhost:8082/actuator/health
- Owner setup status: http://localhost:8082/api/v1/auth/status
- Agent Runtime health: http://localhost:8001/health
- Agent Runtime API docs: http://localhost:8001/docs

## Not yet implemented / deliberately disabled

- No unrestricted global Scout crawler or marketplace scraping.
- No automatic marketplace sign-up or proposal submission. Opportunity intake is manual; proposals are drafts that the owner submits.
- No real paid Execution Connector or autonomous client delivery.
- No dedicated external connectors for DeFi, Web3 bounties, AI jobs, microtasks or data work.
- LLM token/cost ledger and provider-specific cost enforcement are incomplete.
- Scheduled database polling is used, not a complete Transactional Outbox + Redis Streams consumer-group/DLQ architecture.
- Agent registry includes specialist role templates; not every original AIC role has an independent workflow and tool set.
- ERC-20 USDT/USDC indexing, token price feeds, chain reorg/finality handling and automatic income attribution are incomplete; current EVM scanner tracks native transfers only.
- SMTP delivery is waiting for real provider configuration.
- GitHub integration is not active. The project directory has no .git repository or GitHub App credentials. Engineering can register issues and draft plans, but does not commit/push/create PRs.
- Browser automation is not active.
- Prometheus/Grafana dashboards and full distributed tracing are not wired into this release.
- Backup encryption/off-host transfer/retention is not fully automated.
- MFA recovery codes, CSRF/session revocation review and production security review remain outstanding.
- Reverse proxy, TLS, firewall/SSH hardening, resource limits and Gardo VPS deployment remain outstanding.

## Owner's first action

1. Open http://localhost:3001.
2. Create the first owner account with a password of at least 14 characters.
3. Save the TOTP secret in an authenticator app before leaving the one-time setup screen.
4. Sign in with email, password and current six-digit TOTP code.
5. Keep Demo Mode and external execution disabled.

The local fallback encryption/session secrets are development-only. Before production owner setup, configure stable random AIC_SESSION_SECRET and AIC_ENCRYPTION_KEY values. Changing AIC_ENCRYPTION_KEY after MFA enrollment makes the stored TOTP secret unreadable.

## Provider configuration

- LLM: LLM_API_BASE_URL, LLM_API_KEY, LLM_DEFAULT_MODEL.
- Email: SMTP_HOST, SMTP_PORT, SMTP_USERNAME, SMTP_PASSWORD, EMAIL_FROM_ADDRESS, OWNER_NOTIFICATION_EMAIL, ALERT_EMAIL_ENABLED=true.
- Watch-only wallet: public WALLET_PUBLIC_ADDRESS, EVM_RPC_URLS, BLOCKCHAIN_ENABLED=true and matching chain ID.

No provider credentials were configured or fabricated during this implementation. Until configured, LLM falls back to deterministic demo analysis and email notifications remain in the outbox.

## Financial expectations

AIC does not guarantee $10/day. It must measure realized, withdrawable money after platform fees, payment fees, API/hosting costs and labor. Demo scores, estimated project budgets and pending payouts are not realized income.
