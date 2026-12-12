# Local Development Runbook

1. Install Docker Engine and Compose v2; install JDK 21 and Maven 3.9+ for Core test/build work.
2. Copy `.env.example` to `.env`.
3. Replace password and secret placeholders. Keep `.env` out of Git and set mode 0600.
4. Keep `AIC_ENV=local`, `AIC_DEMO_MODE=true` and `AIC_EXECUTION_ENABLED=false`.
5. Validate configuration: `docker compose config`.
6. Start: `docker compose up --build -d`.
7. Inspect: `docker compose ps`, `docker compose logs -f core-api`, and the health endpoints.
8. Stop: `docker compose down`. Persistent volumes remain.
9. To remove local DB/cache data intentionally: `docker compose down -v` (destructive).

## Runtime services

- Web: `http://localhost:3001`
- Core health/readiness: `http://localhost:8082/actuator/health`
- Agent Runtime health: `http://localhost:8001/health`
- PostgreSQL and Redis are internal-only; host ports bind to loopback.
- Core readiness includes PostgreSQL and Agent Runtime health. Core waits for Agent Runtime health before starting.
- Spring local profile enables development-safe defaults. Production profile forces secure session cookies and MFA.

## Task queue operations

The scheduled Core worker claims PostgreSQL tasks with `FOR UPDATE SKIP LOCKED`. Each claim writes a worker identity and attempt row. Heartbeats extend a lease only up to the absolute execution deadline. The recovery scheduler requeues expired attempts or sends exhausted tasks to the DLQ.

Owner APIs:
- `GET /api/v1/tasks/{id}/attempts`
- `GET /api/v1/tasks/dead-letters`
- `POST /api/v1/tasks/{id}/cancel`
- `POST /api/v1/tasks/{id}/retry`

## Agent foundation

- `GET /api/v1/agent-registry` lists the specialist definitions.
- `POST /api/v1/agent-registry/{agentKey}/messages` submits a versioned structured message.
- `GET /api/v1/agent-messages/{messageId}` shows processing state.
- Agent memory is scoped by agent key; private records are not visible to other agents.
- Tool invocations pass through the Core permission/risk gate. A registered PLANNED tool is not executable.
- Execution Agent remains disabled. No external financial or marketplace execution is available.

## Test against an isolated database

Do not run integration tests against the active local AIC database because owner setup and other records are persistent. Create a temporary database and pass its JDBC URL to Maven:

```bash
docker compose exec -T postgres createdb -U aic aic_phase1_test
SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:5433/aic_phase1_test \
SPRING_DATASOURCE_USERNAME=aic SPRING_DATASOURCE_PASSWORD='<local-password>' \
mvn -B verify -f apps/aic-core/pom.xml
docker compose exec -T postgres dropdb -U aic aic_phase1_test
```

Use the actual local PostgreSQL port and credentials from `.env`. The test database is disposable; do not point Flyway tests at production.

Services bind to loopback for local development. Do not expose PostgreSQL or Redis publicly.

## Local security mode

The `local` Spring profile disables API session authentication by setting `aic.security.enabled=false`. This is intended only for a developer workstation; the default and production configuration keep API security enabled. The Agent Runtime also skips Core service-token validation only when `AIC_ENV` is not `production`. Keep local service ports bound to loopback and never reuse this mode for a publicly reachable environment.
