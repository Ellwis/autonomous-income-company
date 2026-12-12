# ADR-0001: Modular Monolith for Core

- Status: Accepted
- Date: 2026-12-12

## Context
The first deployment targets a single VPS. Many microservices would add deployment and observability overhead before scale requires it.

## Decision
Use a modular Spring Boot monolith for the Core. Keep the Python Agent Runtime and workload-specific workers as separate processes. Extract services only when measured throughput, isolation or team ownership justifies the cost.

## Consequences
- Core modules share a deployable unit and transactional boundary.
- Module APIs and dependency direction must remain explicit.
- External and long-running work stays outside HTTP request threads.
