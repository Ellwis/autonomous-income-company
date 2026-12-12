# ADR-0009: PostgreSQL Lease Queue for Phase 1 Task Execution

- Status: Accepted
- Date: 2026-12-12
- Scope: Phase 1 task dispatch and recovery
- Supersedes: ADR-0004 for the Phase 1 task-delivery mechanism only

## Context

AIC currently runs as a single-VPS modular monolith. PostgreSQL is the durable system of record, the task volume is expected to be low initially, and the existing scheduled polling worker is already in use. Introducing an outbox dispatcher and Redis Streams consumer groups immediately would add a second delivery mechanism and a scheduler migration before throughput or independent consumer scaling requires it.

The existing worker had atomic status claiming, but it did not persist worker ownership, expiring leases, execution deadlines, attempt history or a recoverable dead-letter record. A process crash could leave a task RUNNING indefinitely.

## Decision

For Phase 1, keep PostgreSQL as the task queue and harden the existing scheduler incrementally:

- Claim one eligible task in a short database transaction using `FOR UPDATE SKIP LOCKED`, ordered by priority then creation time.
- Persist worker ownership, attempt number, lease expiry and absolute execution deadline.
- Renew leases with owner-checked heartbeats; a heartbeat cannot extend beyond the execution deadline.
- Persist each attempt, its worker identity, timestamps and failure classification.
- Recover expired leases on a scheduled pass. Retry while attempts remain; otherwise persist a dead-letter record.
- Use bounded exponential backoff for execution failures.
- Support owner cancellation and explicit owner-triggered DLQ requeue while retaining prior attempt history.
- Keep the current scheduled polling dispatcher active until crash/restart and concurrency tests prove the replacement behavior.
- Keep Redis for existing coordination/cache use; do not introduce Redis Streams for task delivery in this phase.

## Options considered

### PostgreSQL lease queue (selected)

**Pros:** one durable source of truth, fewer moving parts, transactional claims and attempt records, simple local operations, straightforward recovery.

**Cons:** polling latency, database-backed queue throughput is finite, consumers are coupled to the Core deployment.

### Transactional Outbox + Redis Streams

**Pros:** explicit event publication boundary, consumer groups, independent consumer scaling, useful for higher throughput and multiple consumers.

**Cons:** adds dispatcher/stream/consumer lifecycle, duplicate-delivery handling across two systems, more operational complexity and a migration/shadow-dispatch requirement.

## Consequences

- Task dispatch is at-least-once at the worker boundary. Claim ownership and persisted task state prevent concurrent claims; they do not make arbitrary external side effects exactly-once. External tools must still use idempotency keys.
- The task's absolute execution deadline bounds lease renewal. Runtime HTTP requests also have a finite client timeout.
- A running HTTP request cannot always be interrupted immediately on owner cancellation; the task is marked CANCELLED and any late result is discarded.
- Dead-letter retries are explicit owner actions and preserve the original attempt sequence.
- The Transactional Outbox + Redis Streams design in ADR-0004 remains a future option for event publication or when measured throughput and consumer scaling justify it. It is not the active task-delivery implementation for Phase 1.

## Verification required before changing dispatch

- Concurrent workers never claim the same task.
- Worker termination after claim results in lease expiry and recovery.
- Retry/backoff and exhausted-attempt DLQ behavior are deterministic.
- Cancellation prevents late results from changing task state.
- A manually requeued DLQ task retains its previous attempts and can enter a new retry cycle.
- Full Core tests and a local restart/recovery drill pass before any scheduler replacement.
