# AIC Architecture Overview

**Source baseline:** AIC Implementation Blueprint v1.1  
**Current delivery:** Phase 1 — Foundation

## Architecture style

AIC uses a **modular monolith** for the Java Core, a separately deployed Python Agent Runtime and queue-based workers. It avoids premature microservices while preserving clear boundaries for future extraction.

## Logical view

```mermaid
flowchart TB
  Owner[Owner] --> Web[Next.js Dashboard]
  Web --> Core[Spring Boot Core API]
  Core --> Auth[Identity and Policy Modules]
  Core --> DB[(PostgreSQL)]
  Core --> Outbox[Transactional Outbox]
  Outbox --> Dispatcher[Task Dispatcher]
  Dispatcher --> Queue[(Redis Streams)]
  Queue --> Runtime[Python LangGraph Runtime]
  Runtime --> LLM[LLM Gateway]
  Runtime --> Tools[Allowlisted Tool Registry]
  Tools --> Connectors[Approved Connectors]
  Tools --> Browser[Isolated Playwright Workers]
  Indexer[Watch-only EVM Indexer] --> DB
  Core --> Email[Email Worker]
  Core --> Obs[Metrics, Logs and Traces]
  Runtime --> Obs
```

This is the target architecture. Components are implemented only in their roadmap phase.

## Components

| Component | Responsibility | Technology |
|---|---|---|
| Web | Owner dashboard | Next.js, TypeScript |
| Core | Domain rules, API, authorization, approval and audit | Java 21, Spring Boot |
| Agent Runtime | Versioned AI workflows | Python, LangGraph |
| Database | Durable system state | PostgreSQL |
| Queue/cache | Task delivery, cache and short-lived locks | Redis Streams |
| Browser | Controlled browser tasks | Playwright |
| Finance | Deterministic ledger and profit calculations | Core domain module |
| Blockchain | Public-address transaction observation | EVM RPC, indexer |
| Notifications | Owner alerts and reports | Email |
| Observability | Metrics, logs and traces | Actuator, Prometheus, Grafana |

## Mandatory invariants

1. PostgreSQL is the system of record; Redis is not.
2. Task, event and external-operation IDs are stable and idempotent.
3. Domain state and outbox events are committed in one database transaction.
4. Agents coordinate only through the Orchestrator, contracts and events.
5. CEO Agent is a planner, not a root administrator.
6. Agents are instantiated from reviewed templates and a controlled registry.
7. No private key or seed phrase is accepted or stored.
8. Wallet integration begins watch-only; no server-side signing or outgoing transfer.
9. Estimated, confirmed, paid and wallet-received income are separate.
10. Opportunity execution requires research, verification, testing and approval.
11. Generated code runs in a sandbox; merge and production release require owner approval.
12. Never bypass KYC, CAPTCHA, geography, rate limits, anti-fraud controls or platform terms.
13. Sensitive identity, legal, payment, investment and production actions require owner approval.
14. Budgets, timeouts, retries and concurrency are enforced by trusted server-side code, not prompts.

## Phase boundaries

Phase 1 supplies runnable service shells, database connectivity and migrations, health endpoints, CI, Compose and operational docs. Authentication, durable orchestration, real agents, discovery, verification, finance, wallet monitoring and email delivery are not claimed as implemented yet.
