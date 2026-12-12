# Production Readiness Checklist

Production deployment is not enabled by this foundation.

- [ ] Confirm actual Gardo VPS CPU/RAM/SSD/bandwidth/OS and monthly cost.
- [ ] Configure DNS, TLS, firewall and SSH key-only access.
- [ ] Create unique production secrets; never reuse local `.env`.
- [ ] Deploy encrypted off-host PostgreSQL backups and test restore.
- [ ] Configure monitoring, log rotation, alert delivery and resource limits.
- [ ] Implement Phase 2 identity/security and Phase 3 durable orchestration.
- [ ] Implement policy gates, approval workflow, budget enforcement and kill switch.
- [ ] Select email and LLM providers and verify their terms/eligibility.
- [ ] Keep execution disabled until each connector is reviewed and approved.
- [ ] Configure wallet public address only when Phase 9 is implemented.
