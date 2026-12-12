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
  Core --> Registry[Agent Registry]
  Core --> Orchestrator[Agent Orchestrator]
  Orchestrator --> Messages[Versioned Agent Messages]
  Core --> Memory[Scoped Persistent Memory]
  Core --> DB[(PostgreSQL)]
  Core --> Outbox[Future Transactional Outbox]
  Outbox --> Dispatcher[Task Dispatcher]
  Dispatcher --> Queue[(Redis Streams)]
  Queue --> Runtime[Python LangGraph Runtime]
  Runtime --> Workflows[Independent Specialist Workflows]
  Runtime --> LLM[Optional LLM Gateway]
  Orchestrator --> Runtime
  Core --> Tools[Permission-Gated Tool Registry]
  Runtime --> Tools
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
| Agent Runtime | Versioned specialist workflows; Phase 1 handlers are deterministic and distinct | Python, FastAPI, LangGraph |
| Agent Registry | Identity, workflow, schemas, permissions, tool allowlists and execution limits | Core + PostgreSQL |
| Workflow catalogue | Active handler mapping; prevents routing to undefined legacy workflows | PostgreSQL + Python Runtime |
| Agent Orchestrator | Validates and routes versioned structured messages into durable tasks | Core + PostgreSQL |
| Agent memory | Private/shared scoped knowledge, full-text retrieval and expiry | PostgreSQL |
| Tool Registry | Schema, allowlist, permission, risk and timeout enforcement | Core + PostgreSQL |
| Database | Durable system state | PostgreSQL |
| Task queue | Durable task state, atomic claims, leases, attempts and DLQ | PostgreSQL 17 |
| Cache/coordination | Provisioned for future short-lived coordination/cache use; not used by the task dispatcher | Redis 7 |
| Browser | Controlled browser tasks | Playwright |
| Finance | Deterministic ledger and profit calculations | Core domain module |
| Blockchain | Public-address transaction observation | EVM RPC, indexer |
| Notifications | Owner alerts and reports | Email |
| Observability | Metrics, logs and traces | Actuator, Prometheus, Grafana |

## Mandatory invariants

1. PostgreSQL is the system of record; Redis is not.
2. Task, event and external-operation IDs are stable and idempotent.
3. PostgreSQL owns durable domain and task state. If/when an Outbox is introduced, domain state and its event must commit in one transaction.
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

## Current task execution path (verified)

```mermaid
flowchart LR
  API[Core API] --> DB[(PostgreSQL task row)]
  Poller[Scheduled Core worker] --> Claim[Atomic priority claim\nFOR UPDATE SKIP LOCKED]
  Claim --> DB
  Claim --> Lease[Worker lease + deadline]
  Lease --> Runtime[Python Agent Runtime]
  Runtime --> Result[Transactional result + domain projection]
  Result --> DB
  Recovery[Lease recovery scheduler] --> DB
  Recovery --> Retry[Requeue with backoff]
  Recovery --> DLQ[Dead Letter Queue]
  Owner[Owner] --> Cancel[Cancel / retry DLQ APIs]
  Cancel --> DB
```

The scheduler remains the active dispatcher. Claims and attempt records are committed in PostgreSQL. Heartbeats extend a lease only up to the absolute task execution deadline. Expired leases are recovered; exhausted attempts enter the DLQ. Redis Streams and a Transactional Outbox dispatcher are not active for task delivery in this phase (ADR-0009).

## Phase boundaries

**Implemented in the repository:** owner authentication/MFA, opportunity discovery, verification and approval flows, finance records, watch-only native EVM monitoring, email outbox, Core/Runtime/Web services, PostgreSQL migrations through V12, CI and Compose; PostgreSQL lease queue; 11 specialist definitions; structured message orchestration; distinct deterministic Python workflows; scoped persistent memory; and a permission/risk-gated Tool Registry.

**Still incomplete:** full LLM-powered autonomous business workflows and multi-step LangGraph teams, finance summary/task creation tool executors, UI management for agent profiles/memory/tools, full authorization policy enforcement across all legacy APIs, service-to-service authentication for legacy Runtime routes, distributed tracing, production host hardening and production deployment. The Execution Agent is intentionally disabled.
