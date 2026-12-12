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
- Setup creates a TOTP secret and returns an `otpauth://` URI once; the dashboard renders it as a QR code.
- In Google Authenticator choose `+` → `Scan a QR code`. The manual key remains available as a fallback. Save the account before leaving the one-time setup screen.
- Password is BCrypt-hashed; TOTP secret is AES-GCM encrypted in PostgreSQL.
- The local fallback encryption/session secrets are development-only.
- Do not rotate AIC_ENCRYPTION_KEY after MFA enrollment without a migration/re-enrollment plan.
- If the authenticator is lost, the current MVP has no recovery-code workflow. Do not treat the MFA setup as production-ready until a secure recovery process is implemented.

## Automated opportunity discovery

- Core starts the Scout after a 60-second initial delay, then repeats every six hours. The same six-hour cooldown applies to manual scans.
- Active source: the Remotive public job API. Scout filters remote technical listings against `AIC_SCOUT_PROFILE_SKILLS`, deduplicates canonical URLs and retains the original source link and attribution. Arbeitnow is disabled by default because its general terms restrict commercial use; enable it only after obtaining clear permission.
- Remotive advises a maximum of four API reads per day and delays public API listings by 24 hours. The six-hour cadence enforces that limit. Do not shorten it or add manual polling loops.
- The default country profile is `IR`, configurable with `AIC_SCOUT_COUNTRY_CODE`. A listing is marked `ELIGIBLE` only when it explicitly includes the owner country; `Remote` and `Worldwide` alone are not proof. Otherwise eligibility remains `UNKNOWN`.
- `LIVE` means the configured LLM returned an assessment for the discovered batch. Without both `LLM_API_KEY` and `LLM_DEFAULT_MODEL`, the scan is marked `DEMO` and uses role/skill keyword rules only. `MIXED` means some listings used LLM analysis and others used fallback screening. The first scheduled run fetched 13 public listings and stored 3 matching leads in DEMO mode.
- Check `/api/v1/scout/status` in the authenticated Core API, or the AI Opportunity Scout panel in the dashboard. `/api/v1/scout/runs` returns recent run records. `POST /api/v1/scout/run` manually triggers a scan but respects the cooldown.
- A listing is only a lead. It is not proof of hiring legitimacy, payment reliability, legal country eligibility or a confirmed payout. The owner must inspect all of these before verification or approval.

## Opportunity workflow

1. Review automatically discovered leads in Opportunities. Adding a manual client/project brief is optional.
2. Open the original listing, check its terms and assess whether the work is genuinely available to you.
3. Run or inspect project analysis to review fit, scope, risks and expected effort.
4. Draft a proposal; review it for accuracy and submit it yourself through the permitted channel.
5. Record official terms and payout evidence in Research.
6. Complete Verification. It fails unless independent payout evidence, official terms URL, eligible country, terms review, zero required capital and risk <=40 are present.
7. Record a scope review/sandbox POC/dry-run.
8. Request owner acceptance only when the opportunity reaches TESTED.
9. Accept/reject in Approvals.
10. Convert an accepted opportunity to a client Project, then manage tasks and record actual income/expenses.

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
