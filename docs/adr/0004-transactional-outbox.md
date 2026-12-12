# ADR-0004: Transactional Outbox and Idempotent Consumers

- Status: Accepted
- Date: 2026-12-12

## Context
A database commit followed by a separate queue publish can lose a task if the process stops between those operations. Queue delivery can be repeated.

## Decision
Persist domain changes and outbox events in one database transaction. Dispatch asynchronously. Consumers use stable identifiers and idempotency keys.

## Consequences
Delivery is at least once, not exactly once. Consumers must tolerate redelivery. Retry is bounded; exhausted work moves to DLQ.
