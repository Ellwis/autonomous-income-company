# Operations Guide

## Local service endpoints

| Service | Endpoint | Purpose |
|---|---|---|
| Web | http://localhost:3001 | Owner dashboard |
| Core | http://localhost:8082/actuator/health | Health/readiness |
| Core | http://localhost:8082/api/v1/auth/status | Is one-time owner setup required? |
| Core | http://localhost:8082/api/v1/system/status | Authenticated runtime flags |
| Python | http://localhost:8001/health | LangGraph runtime health |
| Python | http://localhost:8001/docs | Runtime API docs |
| PostgreSQL | 127.0.0.1:5433 | Local development only |
| Redis | 127.0.0.1:6380 | Local development only |

## Common commands

~~~bash
cd /home/elvis/IdeaProjects/autonomous-income-company
docker compose ps
docker compose logs -f core-api
docker compose logs -f agent-runtime
docker compose logs -f web
docker compose restart core-api
docker compose up -d --build
~~~

docker compose down -v is destructive and deletes persistent database/cache volumes.

## Owner setup and MFA

- First owner setup is available only while no owner row exists.
- Setup creates a TOTP secret and returns it once.
- Store the secret in a trusted authenticator app before leaving the setup screen.
- Password is BCrypt-hashed; TOTP secret is AES-GCM encrypted in PostgreSQL.
- The local fallback encryption/session secrets are development-only.
- Do not rotate AIC_ENCRYPTION_KEY after MFA enrollment without a migration/re-enrollment plan.
- If the authenticator is lost, the current MVP has no recovery-code workflow. Do not treat the MFA setup as production-ready until a secure recovery process is implemented.

## Opportunity workflow

1. Add a manually sourced client/project brief.
2. Wait for the analysis task and inspect its output.
3. Draft the proposal; review and submit it yourself through the permitted channel.
4. Record official terms and payout evidence in Research.
5. Complete Verification. It fails unless independent payout evidence, official terms URL, eligible country, terms review, zero required capital and risk <=40 are present.
6. Record a scope review/sandbox POC/dry-run.
7. Request owner acceptance only when the opportunity reaches TESTED.
8. Accept/reject in Approvals.
9. Convert accepted opportunity to a client Project.
10. Manage tasks and record actual income/expenses.

## Safety posture

- Keep demo mode on and external execution off.
- Do not enter seed phrases/private keys anywhere.
- Do not expose PostgreSQL/Redis publicly.
- Do not automate marketplace scraping or proposal submission unless the platform explicitly authorizes it.
- Do not bypass identity, KYC, CAPTCHA, geography, rate-limit or anti-fraud controls.
- No money is spent by AIC in this MVP.
- AI proposal output is a draft and must be checked for truthfulness and scope.
- Estimated or pending income is not realized income.

## Email

Notification records are saved to aic_email_outbox. If SMTP is missing, status is WAITING_CONFIG; if delivery fails, the worker retries up to three attempts and then marks the record DEAD. Email only; Telegram is not used.

## Wallet

Wallet configuration stores only public address, chain and network metadata. Current scanner indexes native coin incoming transfers on the first configured RPC and checks its chain ID. ERC-20 USDT/USDC event indexing, token price feeds, chain reorg/finality handling and source attribution remain incomplete. Never assume a native transfer is attributable to a particular income record without evidence.

## Engineering

Engineering Issues can be registered and a proposed code/test plan can be drafted. GitHub branch/commit/push/PR automation is inactive until a .git repository, allowlisted remote, GitHub App and isolated sandbox are configured. No automated merge or Production deployment.

## Incident handling

1. Stop external actions (they are disabled in this MVP).
2. Preserve logs and timestamps.
3. Do not retry an external financial action manually until idempotency is confirmed.
4. Keep execution disabled.
5. Restore only from a verified backup.
6. Record the incident and corrective action before restarting.

## Backup

The scripts are located in infra/scripts. Configure BACKUP_DIRECTORY to a secure path. The current script creates a PostgreSQL custom-format dump but does not encrypt it or move it off-host by itself. Encrypt and transfer the file to independent storage, enforce retention, and regularly test restore before production use.
