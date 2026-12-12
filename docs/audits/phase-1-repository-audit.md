# AIC Phase 1 — Repository Audit

**Audit date:** 2026-12-12
**Repository:** `/home/elvis/IdeaProjects/autonomous-income-company`
**Branch:** `main` (tracking `origin/main`)
**Audited scope:** Java Core, Python Agent Runtime, Next.js dashboard, PostgreSQL migrations, APIs, Compose, configuration, CI, tests, architecture docs and ADRs.

## Executive summary

AIC is an existing local MVP, not a blank Phase 1 scaffold. It already has a modular Spring Boot Core, a separate FastAPI/LangGraph runtime, a Next.js dashboard, PostgreSQL migrations through V10, Redis coordination, owner password/TOTP authentication, opportunity discovery, approval workflows and local Compose operations.

The repository does **not** yet satisfy the Phase 1 acceptance criteria for durable orchestration, independent specialist agents, persistent agent memory or controlled tools. The architecture overview and ADRs describe parts of a target design that are not present in the running code.

No source files were changed during this audit. Existing uncommitted changes were preserved. No commit, push or deployment was performed.

## Verified implementation inventory

| Area | Verified state |
|---|---|
| Java Core | Spring Boot 3.4.3 / Java 21; modular package layout; JDBC-based SQL access |
| Python Runtime | Python 3.12, FastAPI, LangGraph; project analysis, proposal drafting and opportunity discovery routes |
| Web | Next.js 15.5.29, React 19, TypeScript; one large dashboard page and same-origin Core API proxy |
| Database | PostgreSQL 17; Flyway migrations V1–V10; domain state and audit tables |
| Coordination | Scheduled PostgreSQL polling, atomic status update for claiming, Redis short-lived lock |
| Authentication | One-time owner setup, BCrypt password hash, TOTP MFA, AES-GCM encrypted TOTP secret, HttpOnly/SameSite Strict cookie, login throttling |
| Agents | 23 seeded agent rows; definitions currently contain identity/department/role text only |
| Observability | Actuator health/metrics endpoints and application logs; no consistent correlation ID or structured JSON logging configuration found |
| Deployment | Docker Compose; PostgreSQL and Redis ports bind to loopback; containers use non-root users |
| CI | Java 21, Python 3.12 and Node 22 jobs; PostgreSQL-backed Core verification |

## Phase 1 acceptance assessment

### 1. Repository audit — complete

The Java, Python and frontend source trees, migrations, APIs, Dockerfiles, Compose, environment examples, CI, tests, architecture documents and ADRs were inspected.

### 2. Architecture and infrastructure — partial

**Present:** service separation, modular Core packages, PostgreSQL system of record, Redis, environment-variable configuration, Docker health checks for PostgreSQL/Redis/Core/Runtime, private Docker bridge network and loopback-only host port bindings.

**Gaps:** no explicit graceful-shutdown policy, no Compose CPU/memory limits or log rotation, incomplete service dependency declarations (Core uses Redis and Agent Runtime but does not declare both dependencies), no Web health check, no per-environment property files, limited Hikari tuning, and no consistent structured logging/correlation strategy. The Python Runtime has a health endpoint but no separate readiness/dependency health model.

### 3. Task orchestration — partial; reliability gap is high

**Present:** task creation, idempotency hash, PostgreSQL persistence, scheduled polling, conditional atomic claim, Redis lock attempt, bounded retries and exponential delay.

**Missing or incomplete:** priority, explicit task owner/worker identity, lease expiry, stale RUNNING recovery, execution timeout enforcement, cancellation, failure classification, dead-letter storage, per-attempt history and auditable claim/recovery events. The task API permits a missing Idempotency-Key and substitutes a random value, so client retries without that header are not idempotent. The current worker does not make task completion and related opportunity updates one atomic transaction.

The Redis lock is advisory in the current implementation; the database conditional claim is the actual duplicate-claim guard. The worker does not yet have a proven restart-recovery path.

### 4. Multi-agent foundation — incomplete

The database contains 23 seeded agent records, but this is not yet a controlled Agent Registry. The records do not define versioned configuration, typed input/output schemas, tool allowlists, permission profiles, execution budgets, timeouts or operational status contracts.

The Python `/v1/agents/plan` endpoint currently returns a fixed two-task plan. The project-analysis graph has separate normalization, analysis and proposal nodes, but the 11 required specialist agents do not have independent handler/workflow definitions. There is no centralized Agent Orchestrator that validates and routes versioned agent messages.

### 5. Agent memory and tools — missing

No persistent agent-memory schema or retrieval/ownership service was found. LangGraph state is request/workflow scoped; no durable checkpointer or memory retrieval layer is configured.

No controlled Tool Registry or permission-aware tool execution gateway was found. Existing source connectors and runtime functions are application code paths, not tools registered with schemas, risk levels, timeouts and enforced permissions.

## Security findings

**Positive controls**
- Owner password hashes use BCrypt with work factor 12.
- TOTP enrollment secret is encrypted at rest.
- Session cookie is HttpOnly and SameSite Strict.
- Login failures are throttled using persisted attempts.
- `.env` is not tracked and currently has mode 0600.
- PostgreSQL and Redis are bound to 127.0.0.1 on the host; internal services use a private bridge network.
- Core, Runtime and Web Docker images run as non-root users.

**Gaps to address**
- Authorization currently reduces to authenticated owner access; no agent/tool permission enforcement or fine-grained authorization exists.
- CSRF is disabled. SameSite=Strict is useful defense-in-depth, but cookie-authenticated state-changing requests should also have an explicit CSRF/Origin strategy.
- Agent Runtime HTTP routes have no service-to-service authentication; network isolation is currently the primary boundary.
- The JWT filter maps a valid token to ROLE_OWNER without re-checking the owner's current enabled state; logout clears the browser cookie but does not revoke a token server-side.
- High-risk operations need a server-enforced permission/approval gate, not prompt-only policy.
- LLM token/cost budgets and per-agent execution limits are not enforced in the current runtime.

## Data and API findings

- Core uses `JdbcTemplate` and SQL migrations; no JPA entity classes or Spring Data JPA repositories were found. The JPA starter is present and Hibernate starts with zero entities.
- Flyway V1–V10 exist; no outbox, task-attempt, DLQ, agent-memory, tool-registry or structured agent-message tables exist.
- Existing API validation and a global error response handler are present, but API-level coverage is narrow and unexpected errors are not consistently logged with a correlation ID.
- The dashboard API proxy forwards cookies and authorization headers to Core and returns a generic 503 on upstream connection failure.

## Documentation inconsistencies

- `docs/architecture/overview.md` depicts Transactional Outbox, Redis Streams, consumer workers and a Tool Registry as target components, but explicitly notes that they are not all implemented.
- The same overview's phase-boundary paragraph says authentication and LangGraph are not implemented, which is stale relative to the repository.
- ADR-0004 accepts a Transactional Outbox + DLQ design, but there is no corresponding database outbox or dispatcher implementation.
- ADR-0003 describes Redis Streams as a coordination mechanism, while the actual task worker polls PostgreSQL and uses Redis only for short-lived locks.
- The README and status document should distinguish the seeded agent catalogue from a real registry/orchestrator.

## Baseline verification

| Check | Result |
|---|---|
| Core, JDK 21, isolated PostgreSQL test database | 18 tests passed; 0 failures/errors |
| Core, JDK 25 | 3 Mockito tests errored because bundled Byte Buddy 1.15.11 does not support Java 25 bytecode |
| Core, existing local `aic` database | 2 auth integration tests failed because the database already contains the one-time owner account; this is test-data isolation, not a clean-database failure |
| Python Runtime | 15 passed |
| Web QR test | 1 passed |
| Web TypeScript typecheck | passed |
| Web production build | passed |
| Docker Compose config validation | passed |
| Core Actuator health | UP |
| Python Runtime health | UP; demo mode; external execution disabled |
| Git whitespace check | passed |
| `.env` tracking/permissions | not tracked; mode 0600 |

A temporary database named `aic_phase1_test` was created solely for the clean Core test run and dropped after verification. The existing `aic` database was not modified.

## Prioritized gaps

| Priority | Gap | Impact |
|---|---|---|
| P0 | Task lease/recovery/timeout/cancellation/DLQ and execution audit | Tasks can remain RUNNING indefinitely after process failure |
| P0 | Agent permissions and controlled tool invocation | Specialist agents cannot safely receive bounded capabilities |
| P1 | Real agent registry, structured messages and orchestrator | Existing agent rows do not represent independent agents |
| P1 | Persistent, scoped agent memory | No reusable or isolated long-term context |
| P1 | Runtime service identity and CSRF/Origin controls | Trust boundary relies too heavily on network topology |
| P1 | Structured logs, correlation IDs, graceful shutdown and resource limits | Harder incident diagnosis and predictable operations |
| P2 | Test isolation and task/agent/security failure tests | Current test suite does not prove orchestration reliability |
| P2 | Architecture/ADR/status documentation alignment | Planned and implemented behavior can be confused |

## Recommended implementation sequence

1. Preserve the current PostgreSQL scheduler while adding a lease-based claim/recovery model, task attempt history, failure classification, cancellation and DLQ semantics; test crash/restart behavior before changing dispatch.
2. Implement versioned specialist agent definitions and a Core-owned Registry/Orchestrator. Keep permissions, budgets and approvals authoritative in Core; route structured versioned messages to Python workflows.
3. Add persistent scoped memory and a tool catalogue with allowlists, JSON schemas, risk levels, timeouts and server-side authorization.
4. Harden Compose/runtime lifecycle, health/readiness, config profiles, structured logs, request correlation and resource bounds.
5. Align README, implementation status, architecture overview, ADRs and local-development instructions with verified behavior.

## Architecture decision requiring explicit review

The accepted ADR-0004 proposes a Transactional Outbox and Redis Streams. The current deployment is a single-VPS modular monolith with PostgreSQL as the system of record and a low-volume scheduled task worker. Before introducing Redis Streams, a second delivery mechanism and dual-dispatch transition, choose one of these paths:

- **Path A — PostgreSQL queue hardening first (recommended for the current deployment):** use atomic `FOR UPDATE SKIP LOCKED` claims, worker leases, recovery, durable attempt history and DLQ in PostgreSQL. Retain the current polling scheduler until the new path passes concurrency and restart tests. Revisit Redis Streams when measured throughput or independent consumer scaling justifies it.
- **Path B — Implement ADR-0004 now:** add transactional outbox + dispatcher + Redis Streams consumer groups, retain the current scheduler during shadow/parallel validation, then switch only after reliability tests and reconciliation prove no lost work.

No scheduler replacement or Redis Streams migration was performed during the audit.

---

## Post-audit implementation — Path A and Phase 1 foundations

**Approval:** Owner selected Path A (PostgreSQL lease queue).
**Implementation date:** 2026-12-12
**Deployment state:** Local source changes only. No commit, push, deployment or migration against the active application database.

### Task orchestration delivered

- Added migration V11 with task priority, worker ownership, lease expiry, absolute execution deadline, heartbeat timestamp, timeout, failure classification, attempt history and DLQ.
- Claims now use one atomic `FOR UPDATE SKIP LOCKED` statement, ordered by priority and creation time.
- Enforced per-agent concurrent execution limits from the Agent Registry.
- Added bounded worker heartbeats that cannot extend beyond the execution deadline.
- Added recovery of expired leases, exponential retry/backoff, failure classification and dead-letter persistence.
- Added owner cancellation and explicit DLQ requeue. A cancelled running HTTP request may finish in the background, but its result cannot update the task.
- Added deterministic payload-hash idempotency when clients omit an Idempotency-Key; explicit keys remain supported.
- Kept the scheduled polling worker active. Redis Streams and a Transactional Outbox dispatcher were not introduced.

### Infrastructure delivered

- Added Core graceful shutdown and scheduler termination waits.
- Added Hikari connection/validation timeouts and Logstash-format structured console logs.
- Added a Core Agent Runtime health indicator and readiness-group dependency on PostgreSQL and Agent Runtime.
- Added local and production Spring profiles.
- Added Compose dependency ordering, Web health check, CPU/memory caps, stop grace periods and bounded local log rotation.
- Added a production shared-token check for structured Core-to-Agent-Runtime execution. Legacy Runtime routes still rely on private network isolation.

### Multi-agent foundation delivered

- Added migration V12 to extend the Agent Registry with version, workflow key, status, config, input/output schemas, tool allowlist, permission profile, timeout, concurrency, token/input-output budget and model tier; added the PostgreSQL workflow catalogue.
- Seeded all 11 required specialist definitions. Each has a distinct workflow key and permission profile. Added a separate active workflow catalogue so legacy agent rows without handlers cannot be dispatched through the new Orchestrator.
- Added a Core-owned Agent Orchestrator that validates input schemas, writes versioned messages with correlation/idempotency IDs, and creates durable execution tasks in one transaction.
- Added distinct deterministic Python handlers for CEO planning, opportunity discovery planning, research synthesis, evidence verification, strategy scoring, approval-gated execution, engineering planning, marketing drafting, finance analysis, outcome learning and security review.
- Execution Agent is explicitly disabled. No wallet, payment, filesystem, shell or marketplace execution is enabled.

### Memory and tool foundation delivered

- Added persistent agent memory with six categories, namespaces, private/shared visibility, PostgreSQL full-text ranking, expiry filtering and scheduled expiry cleanup.
- Private memories are scoped to their owning agent. Shared memories require an explicit permission grant.
- Added Tool Registry metadata for schemas, required grants, timeout, risk and availability.
- Added a controlled invocation gateway with agent allowlist checks, permission checks, risk ceiling, input/output schema validation, bounded execution timeout and audit events.
- Enabled only memory search, memory store and read-only opportunity lookup. Finance summary and task creation remain PLANNED, not executable.

### Updated verification

| Check | Result |
|---|---|
| Spring Core full verification, JDK 21, isolated PostgreSQL DB | 43 passed, 0 failures, 0 errors, 0 skipped |
| Python Agent Runtime tests | 22 passed |
| Next.js QR test | 1 passed |
| Next.js TypeScript typecheck | passed |
| Next.js production build | passed |
| Docker Compose config validation | passed |
| Git whitespace check | passed |
| Runtime and Core local health before source changes were built/restarted | previously UP; not used as proof of the newly built source |

The isolated test database applied Flyway V1–V12 and was removed after testing. The active local application database remains at V10 because the application was not restarted and no migration was applied to it. This is intentional under the no-deploy instruction.

### Files added or changed by the Phase 1 work

**Database and Core**
- `apps/aic-core/src/main/resources/db/migration/V11__reliable_task_leases_and_dead_letters.sql`
- `apps/aic-core/src/main/resources/db/migration/V12__agent_registry_memory_and_tools.sql`
- `apps/aic-core/src/main/resources/application-local.properties`
- `apps/aic-core/src/main/resources/application-production.properties`
- `apps/aic-core/src/main/java/com/aic/core/agents/application/AgentTaskLeaseService.java`
- `AgentTaskResultService.java`, `AgentTaskWorker.java`, `AgentTaskService.java`
- `AgentRegistryService.java`, `AgentSchemaValidator.java`, `AgentOrchestrator.java`
- `AgentMemoryService.java`, `AgentToolRegistryService.java`, `AgentToolInvocationService.java`
- `AgentRuntimeHealthIndicator.java`, `AgentRuntimeClient.java`
- `AgentTaskController.java`, `AgentRegistryController.java`

**Python Runtime**
- `apps/aic-agent-runtime/app/agent_workflows.py`
- `apps/aic-agent-runtime/app/main.py`
- `apps/aic-agent-runtime/tests/test_agent_workflows.py`
- `apps/aic-agent-runtime/tests/test_agent_execution_api.py`

**Tests**
- `AgentTaskLeaseServiceIntegrationTest.java`
- `AgentFoundationIntegrationTest.java` (including structured-message success transition)
- `AgentRuntimeHealthIndicatorTest.java`

**Configuration, API contract and docs**
- `docker-compose.yml`, `.env.example`, `apps/aic-core/src/main/resources/application.properties`
- `contracts/openapi/core-api.yaml`
- `README.md`, `IMPLEMENTATION_STATUS.md`
- `docs/architecture/overview.md`
- `docs/adr/0009-postgresql-lease-queue.md`, `docs/adr/0010-agent-registry-memory-tools.md`
- `docs/runbooks/local-development.md`, `docs/runbooks/production-readiness.md`
- `docs/security/threat-model.md`

### Remaining Phase 1 gaps

- Full CSRF strategy and server-side session revocation.
- Service-token enforcement on legacy Runtime analysis/scout routes.
- Full LLM token/cost accounting; current per-agent limits are bounded input/output bytes and execution metadata, not provider token billing.
- Tool output/permission foundation exists, but finance summary and task creation executors remain planned.
- Full LLM-powered multi-step specialist workflows and richer LangGraph subgraphs remain future work.
- Production load/restart drills, distributed tracing, Prometheus/Grafana dashboards, off-host backups and host hardening remain outstanding.
- The active local database is still V10 until the user chooses to restart/migrate the local app. No migration was applied to it here.
