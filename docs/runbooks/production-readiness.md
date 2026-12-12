# Production Readiness Checklist

Production deployment is not enabled by this foundation. Local code and isolated test migrations are not deployed to the Gardo VPS.

## Infrastructure and secrets

- [ ] Confirm actual Gardo VPS CPU/RAM/SSD/bandwidth/OS and monthly cost.
- [ ] Configure DNS, TLS, reverse proxy, firewall and SSH key-only access.
- [ ] Create unique production secrets; never reuse local `.env`.
- [ ] Set a high-entropy `AIC_AGENT_RUNTIME_TOKEN` shared by Core and Agent Runtime.
- [ ] Configure strong `AIC_SESSION_SECRET` and `AIC_ENCRYPTION_KEY` before first owner setup.
- [ ] Deploy encrypted off-host PostgreSQL backups and test restore.
- [ ] Configure host-level monitoring, log shipping, alert delivery and capacity planning.
- [ ] Confirm Compose CPU/memory caps against measured VPS capacity.

## Security and policy

- [ ] Complete CSRF protection and server-side session revocation.
- [ ] Enforce service authentication on all legacy Agent Runtime analysis/scout routes, not only structured agent execution.
- [ ] Review authorization boundaries and rate limits for every owner API.
- [ ] Add MFA recovery codes and documented account recovery.
- [ ] Review agent permission profiles, tool allowlists, memory sharing and approval gates.
- [ ] Keep Execution Agent disabled until every connector has a reviewed policy, idempotency strategy, budget and kill switch.
- [ ] Complete threat-model review, dependency scanning and external security review.

## Reliability and observability

- [ ] Run task crash/restart drills on the production-like host.
- [ ] Verify expired lease recovery, duplicate-claim prevention, DLQ requeue and database restore.
- [ ] Configure Prometheus/Grafana dashboards, alerting and distributed trace correlation.
- [ ] Validate structured log retention and redaction.
- [ ] Run load tests for per-agent concurrency, execution deadlines and memory/tool timeouts.
- [ ] Decide whether measured throughput justifies Transactional Outbox + Redis Streams; do not replace the PostgreSQL scheduler without shadow validation.

## Product readiness

- [ ] Select email and LLM providers and verify their terms/eligibility.
- [ ] Verify country eligibility and payment rails for every opportunity source.
- [ ] Keep browser automation and paid execution disabled until reviewed.
- [ ] Configure wallet public address only when wallet monitoring is reviewed; no private key or server-side signing.
- [ ] Complete Phase 2+ business workflows before claiming autonomous income generation.

- [ ] Confirm `aic.security.enabled=true` and `AIC_ENV=production`; local security bypass must never be enabled on a public deployment.
