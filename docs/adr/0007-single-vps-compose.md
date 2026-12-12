# ADR-0007: Single-VPS Docker Compose

- Status: Accepted for MVP
- Date: 2026-12-12

## Decision
Use Docker Compose for the MVP. Pin image versions, run containers as non-root where practical, expose only required local development ports, use health checks and persistent volumes, and require encrypted off-host backups before production operation.

## Consequences
A single VPS is a single point of failure. High availability is not claimed. Resource limits must be set using the actual VPS plan and measured load.
