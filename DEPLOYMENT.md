# Deployment Guide

## Current release status

The current Compose stack is a local MVP. Do not expose it to the public internet or deploy it as a production autonomous income system yet. It contains owner authentication/MFA, automated Remotive opportunity discovery, opportunity analysis, research/verification/test records, manual owner approvals, project delivery and basic finance. Real external execution remains disabled.

## Local Compose deployment

~~~bash
cd /home/elvis/IdeaProjects/autonomous-income-company
chmod 600 .env
mvn -B -DskipTests package -f apps/aic-core/pom.xml
docker compose config
docker compose up --build -d
docker compose ps
~~~

Services are loopback-bound:
- Web: 127.0.0.1:3001
- Core API: 127.0.0.1:8082
- Agent Runtime: 127.0.0.1:8001
- PostgreSQL: 127.0.0.1:5433
- Redis: 127.0.0.1:6380

Do not use docker compose down -v; it deletes persistent PostgreSQL and Redis data.

## Automated opportunity discovery

The Scout starts 60 seconds after Core starts and then runs every six hours. It reads the Remotive public job API, keeps the original listing URL/source attribution and filters for remote technical skills. Remotive advises a maximum of four reads per day and delays its public API listings by 24 hours; the six-hour interval enforces that cadence. The default country profile is `IR` (`AIC_SCOUT_COUNTRY_CODE`) and eligibility remains UNKNOWN unless an original listing explicitly confirms the country. Arbeitnow is disabled by default until commercial-use permission is clear. Manual scans use the same six-hour cooldown.

For semantic LLM screening, configure `LLM_API_KEY` and `LLM_DEFAULT_MODEL`; without both, Scout runs in DEMO keyword-screening mode.

## First owner setup

Open http://localhost:3001. Create the first owner account with a 14+ character password. AIC displays a TOTP QR code: in Google Authenticator tap `+` → `Scan a QR code` and scan it. The manual setup key is also available as a fallback. Keep the setup screen open until the account appears in your authenticator, then sign in using email, password and the current six-digit code. The QR code and secret are displayed only during this one-time setup session.

Before setting up the owner on a production environment:
- Generate a unique random AIC_SESSION_SECRET (32+ characters).
- Generate a unique random AIC_ENCRYPTION_KEY (32+ characters).
- Set AIC_SESSION_COOKIE_SECURE=true when HTTPS is terminated in front of the app.
- Set AIC_MFA_REQUIRED=true.
- Do not change the encryption key after enrolling MFA unless you have a reviewed key-rotation/re-enrollment plan.

## Optional providers

### LLM
Configure LLM_API_BASE_URL, LLM_API_KEY, LLM_DEFAULT_MODEL; then rebuild agent-runtime. The current runtime uses an OpenAI-compatible Chat Completions endpoint. No actual model call occurs with blank credentials.

### Email
Configure SMTP host/port/user/password, EMAIL_FROM_ADDRESS, OWNER_NOTIFICATION_EMAIL and set ALERT_EMAIL_ENABLED=true. No emails are delivered until these values are valid. Email is the only notification channel.

### Wallet
Configure only a public address, one RPC URL and the matching chain ID. Never provide a seed phrase or private key. The current scanner supports native EVM coin transfers only.

### GitHub
The local Git repository is connected to GitHub. A GitHub App integration for dashboard-controlled branch/commit/PR automation is not active yet.

## Production prerequisites (not yet complete)

- Confirm actual Gardo VPS CPU/RAM/SSD/bandwidth, OS and monthly cost.
- Harden the OS and SSH; use key-only access and firewall rules.
- Add a reverse proxy and valid TLS. The current Compose stack has no production reverse proxy.
- Store secrets outside Git using restricted permissions or a secret manager.
- Set real session/encryption keys before owner setup.
- Configure encrypted off-host PostgreSQL backups and perform restore drills.
- Add log rotation, monitoring, alerting and resource limits.
- Complete durable task outbox/consumer recovery and server-side tool/budget policies.
- Implement/verify connectors one by one under platform terms.
- Complete ERC-20 event indexing before presenting USDT/USDC balances as indexed.
- Complete MFA recovery procedure, CSRF/session revocation review and penetration/security review.
- Keep AIC_DEMO_MODE=true and AIC_EXECUTION_ENABLED=false until each external connector passes its own acceptance and security review.

## Rollback

Before every schema migration in a later release, create and verify a DB backup. Roll back application images while preserving the database volume. Do not delete the PostgreSQL volume as a rollback strategy.
