# ADR-0003: PostgreSQL System of Record

- Status: Accepted
- Date: 2026-12-12

## Decision
PostgreSQL owns durable domain state, audit and financial records. Redis is limited to streams, cache and short-lived coordination. Redis data must be rebuildable from durable state where applicable.
