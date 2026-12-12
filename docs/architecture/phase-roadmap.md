# AIC Delivery Roadmap

| Phase | Scope | Acceptance gate |
|---|---|---|
| 0 — Architecture Freeze | ADRs, domain dictionary, threat model, API/event contracts | Stack, boundaries and safety controls reviewed |
| 1 — Foundation | Monorepo, Compose, PostgreSQL, Redis, Core/Web/Runtime shells, CI, health checks | One-command local startup; health checks pass; DB is private |
| 2 — Identity/Security | Login, Argon2id/BCrypt, sessions, MFA, RBAC, rate limits, audit, kill switch | Unauthorized access denied; sensitive actions audited |
| 3 — Orchestration | Missions, tasks, state machine, outbox, dispatcher, leases, retry, DLQ, idempotency | Restart-safe delivery; duplicate messages cause no duplicate effect |
| 4 — Agent Runtime | LangGraph, registry, tools, prompt versions, LLM gateway, budgets, checkpoint | Tool allowlist and budgets enforced; workflow recovery tested |
| 5 — Discovery | Source registry, scout, scheduler, canonical URL, deduplication, evidence | Every opportunity has source and discovery time |
| 6 — Research/Verification | Reports, checklists, evidence, risk, eligibility and ToS review | No unsupported opportunity passes verification |
| 7 — Testing | Test plans, sandbox, cost/time limits, test results, approval | Limits enforced; estimated revenue remains separate |
| 8 — First Execution Connector | One low-risk connector, contract tests, rate limits, circuit breaker, dry-run | Repeated request has no repeated external effect |
| 9 — Finance/Wallet | Ledger, currencies, rates, public wallet, chain/token registry, indexer | No private key; deduplication and unattributed state work |
| 10 — Email/Dashboard | Provider, templates, queue, human task, alerts, daily report | Email is sole channel; retries and logs observable |
| 11 — Engineering | GitHub App, allowlist, branch, scan, sandbox, commit/PR | No merge/deploy/secret access; every PR traceable |
| 12 — Optimization | Profitability, stop-loss, agent metrics, concurrency, memory review | Agents cannot change permissions/budgets; rollback works |

A phase is complete only after tests, security review, observability, docs and acceptance criteria pass.
