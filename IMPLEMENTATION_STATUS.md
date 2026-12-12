# AIC — Implementation Status

**Local project:** /home/elvis/IdeaProjects/autonomous-income-company
**Release:** Local MVP with initial income workflows and MetaMask execution adapter
**Runtime mode:** Demo; marketplace execution disabled; native MetaMask transfers require owner approval
**Gardo VPS:** Not deployed.

## Implemented

- First-run owner setup and password/TOTP MFA flows remain implemented, but Core API authentication is temporarily disabled by default (`AIC_SECURITY_ENABLED=false`) at owner request.
- Agent Runtime service-token authentication is also temporarily disabled by default (`AIC_AGENT_RUNTIME_AUTH_ENABLED=false`). Do not expose either service publicly until both controls are restored.
- Spring Boot Core APIs and PostgreSQL migrations through V14 in the codebase (V14 adds wallet challenges, research runs, ERC-20 metadata, bounded learning profiles and MetaMask execution tracking; V14 validated on disposable PostgreSQL 17; local application DB remains V10 and is not migrated).
- Mission/task records, priority-ordered PostgreSQL `FOR UPDATE SKIP LOCKED` claiming, per-agent concurrency limits, worker ownership, expiring leases, bounded heartbeats, execution deadlines, restart recovery, exponential retry/backoff, failure classification, cancellation, attempt history and owner-triggered dead-letter requeue. Existing polling scheduler remains active; Redis is provisioned but not used for task delivery.
- Python FastAPI + LangGraph workflow for project analysis and proposal drafting.
- Optional OpenAI-compatible Chat Completions integration; deterministic demo fallback when the LLM key/model are absent.
- Automated opportunity Scout: Remotive, Himalayas and Remote OK public feeds; role-aware technical-skill filtering, canonical URL deduplication, source attribution, country-eligibility screening, persistent scan history, six-hour cooldown and owner email notification. Arbeitnow remains disabled pending terms approval. Upwork and Freelancer.com are disabled under their published Iran restrictions; Fiverr remains pending an approved developer application and OAuth access.
- LLM-based fit/risk assessment when an API key and model are configured; explicit deterministic Demo fallback when they are not. Core-to-runtime discovery transport is covered by an HTTP client test, and the runtime supports body or query-based requests.
- Manual opportunity intake remains optional; fit/risk/effort analysis and proposal drafts are retained.
- Owner-entered and automatically collected Research evidence through Tavily Search, with attributed multi-source findings. Payout/terms/eligibility/capital verification gates still require owner review; automatic research never marks evidence VERIFIED.
- Owner approval before opportunity conversion to a client project.
- Project delivery tasks and status tracking.
- Income/expense records and BigDecimal profit calculations; currencies are not combined. Payment records support idempotent expected/received states. Incoming MetaMask native/ERC-20 transfers can be indexed and owner-recognized as realized income; no bank integration exists.
- SMTP outbox and scheduled daily operations report.
- Central Agent Registry with 11 required specialist definitions, versioned input/output schemas, per-agent configuration, tool allowlists, permission profiles, execution limits and status. A separate workflow catalogue ensures only agents with an active handler can be orchestrated. Structured, idempotent agent messages are routed by a Core-owned Orchestrator to distinct deterministic Python workflows; external Execution Agent remains disabled.
- Persistent agent memory with private/shared visibility, category, namespace, full-text relevance retrieval, owner isolation and expiry cleanup.
- Controlled Tool Registry with input schemas, required permissions, risk ceiling, availability and timeouts. Only memory search/store and opportunity read executors are enabled; finance summary/task creation remain planned. Every invocation is permission-checked and audited.
- Agent registry performance metrics and versioned self-improvement profiles. Daily learning automatically adjusts bounded strategy-scoring weights after at least five recent outcomes; permissions, prompts, tools, budgets and model access remain immutable.
- Infrastructure hardening: graceful shutdown, Hikari timeouts, JSON structured console logs, Core readiness checks for PostgreSQL and Agent Runtime, environment-specific local/production profiles, Compose service dependency ordering, health checks, resource caps and log rotation. Runtime service-token validation is temporarily disabled by default; restore it before public/production deployment.
- Engineering issue register and change/test-plan drafts.
- Initial Opportunity Ecosystem source registry with terms approval gates; Core passes the approved-source allowlist to Agent Runtime.
- Evidence-backed Research & Validation: owner-reviewed official-terms, payout and country-eligibility evidence is required for verification.
- Approval-gated Execution Engine with durable plans and request fingerprints. In addition to DRY RUN, owner-approved native EVM transfers can be submitted by MetaMask and checked against the approved plan through RPC; marketplace submissions and ERC-20 outgoing transfers remain disabled.
- Payment expectation/confirmation/receipt ledger with idempotent requests; verified MetaMask incoming transfers can also create a single realized-income record after owner recognition.
- Self-Improvement outcome capture and 30-day quality/reliability reviews; recommendations require owner review and never mutate agent permissions or budgets.
- MetaMask EIP-191 wallet ownership verification, watch-only native/ERC-20 incoming scanner with configurable confirmations, owner-controlled income recognition and explicit native-coin transfer approval.
- Next.js dashboard for setup/login, public opportunity feeds, independent research, evidence verification, projects, approvals, finance/payment records, native MetaMask execution, agents, automatic learning profiles, wallet and email.
- Docker Compose local deployment and operational documentation.

## Current local verification

| Check | Result |
|---|---|
| Spring Core tests | **55 passed, 0 failures, 0 errors, 0 skipped** (JDK 21, isolated PostgreSQL 17 test DB; V14 applied only to disposable DB) |
| Python Agent Runtime tests | **29 passed** |
| Next.js MFA QR rendering test | **1 passed** |
| Next.js typecheck / production build | **Passed on Next.js 15.5.29 + React 19.0.1** |
| npm production dependency audit | **0 vulnerabilities** |
| Docker Compose config | **Passed** |
| Core health | **HTTP 200 / UP** |
| Owner setup status | **HTTP 200 / setupRequired=true** |
| Python Runtime health | **HTTP 200 / UP / LangGraph enabled** |
| Dashboard | **HTTP 200** |
| Same-origin API proxy | **HTTP 200** |
| First scheduled Scout run | **COMPLETED / DEMO; 13 source listings fetched, 3 relevant leads stored, 0 duplicates** |
| Anonymous Core API endpoint | **HTTP 200 (authentication intentionally disabled)** |
| PostgreSQL migration version | **V14 in disposable test DB; local application DB remains V10 (not migrated/deployed)** |
| .env permissions | **0600** |

Local service URLs:
- Dashboard: http://localhost:3001
- Core health: http://localhost:8082/actuator/health
- Owner setup status: http://localhost:8082/api/v1/auth/status
- Agent Runtime health: http://localhost:8001/health
- Agent Runtime API docs: http://localhost:8001/docs

## Not yet implemented / deliberately disabled

- These are still bounded first integrations, not a fully autonomous income company. Public feeds discover remote jobs; they do not bid or submit applications. Research requires `TAVILY_API_KEY` and remains owner-verified. MetaMask supports explicit native transfers only; ERC-20 outbound transfers and automatic DeFi activity are disabled. Learning changes only strategy-scoring weights. See `docs/business-workflows/initial-capabilities.md` and `docs/business-workflows/phase-3-integrations.md`.

- Scout connects to Remotive, Himalayas and Remote OK public job feeds. These are remote-job feeds, not full freelance marketplaces. Fiverr is pending official developer approval; Upwork and Freelancer.com are disabled under published Iran restrictions. Discovery does not cover Web3 bounties, microtasks or all global income sources.
- Scout discovery now runs automatically; manual intake remains optional. There is still no automatic marketplace sign-up or proposal submission. Proposals are drafts the owner submits.
- No automated marketplace application/bid submission or client delivery. Native EVM coin transfers can be executed only through an approved plan and a separate MetaMask confirmation; no unattended signing is possible.
- No dedicated external connectors for DeFi, Web3 bounties, AI jobs, microtasks or data work.
- LLM token/cost ledger and provider-specific cost enforcement are incomplete.
- Task dispatch currently uses the PostgreSQL lease queue with durable attempt history and DLQ. Transactional Outbox + Redis Streams consumer groups are deliberately deferred; the polling scheduler remains the active dispatcher.
- Specialist workflows in Phase 1 are deterministic foundation handlers, not full autonomous business workflows or LLM-powered multi-step LangGraph teams. Execution Agent is intentionally disabled. Finance summary and task creation tools remain registered as PLANNED.
- ERC-20 incoming indexing is implemented only for explicitly allowlisted contracts in `AIC_EVM_TOKENS`; token prices, chain reorg rollback and automatic income recognition are not implemented. Incoming transfers require owner recognition. ERC-20 outgoing transfers remain disabled.
- SMTP delivery is waiting for real provider configuration. Scout email notifications are queued only when an owner email address is set.
- The local Git repository is connected to GitHub. Engineering dashboard automation still has no GitHub App integration and cannot create commits or PRs by itself.
- Browser automation is not active.
- Prometheus/Grafana dashboards and full distributed tracing are not wired into this release.
- Backup encryption/off-host transfer/retention is not fully automated.
- Core API authentication and Agent Runtime service-token authentication are temporarily disabled by owner request. Do not expose services publicly. Restore both controls before production/public deployment. MFA recovery codes, CSRF/session revocation review and production security review remain outstanding.
- Reverse proxy, TLS, firewall/SSH hardening, host-level capacity planning and Gardo VPS deployment remain outstanding. Compose now applies per-service CPU/memory caps and local log rotation.

## Owner's first action

1. Open http://localhost:3001.
2. Create the first owner account with a password of at least 14 characters.
3. Save the TOTP secret in an authenticator app before leaving the one-time setup screen.
4. Sign in with email, password and current six-digit TOTP code.
5. Keep Demo Mode and external execution disabled.

The local fallback encryption/session secrets are development-only. Before production owner setup, configure stable random AIC_SESSION_SECRET and AIC_ENCRYPTION_KEY values. Changing AIC_ENCRYPTION_KEY after MFA enrollment makes the stored TOTP secret unreadable.

## Provider configuration

- LLM: `LLM_API_BASE_URL`, `LLM_API_KEY`, `LLM_DEFAULT_MODEL`. Both API key and model are required for LIVE Scout assessment; otherwise the Scout is marked DEMO.
- Email: SMTP_HOST, SMTP_PORT, SMTP_USERNAME, SMTP_PASSWORD, EMAIL_FROM_ADDRESS, OWNER_NOTIFICATION_EMAIL, ALERT_EMAIL_ENABLED=true.
- Research: `TAVILY_API_KEY` for independent multi-source research.
- MetaMask: connect from the dashboard and verify ownership with the one-time signature. For indexing and transaction verification, configure `EVM_RPC_URLS`, `BLOCKCHAIN_ENABLED=true`, `BLOCKCHAIN_CONFIRMATIONS` and (for ERC-20) `AIC_EVM_TOKENS=chainId:contractAddress:symbol:decimals`. The first RPC endpoint must match the connected wallet network.

No provider credentials were configured or fabricated during this implementation. Until configured, LLM falls back to deterministic demo analysis and email notifications remain in the outbox.

## Financial expectations

AIC does not guarantee $10/day. It must measure realized, withdrawable money after platform fees, payment fees, API/hosting costs and labor. Demo scores, estimated project budgets and pending payouts are not realized income.
