# Local Development Runbook

1. Install Docker Engine and Compose v2.
2. Copy `.env.example` to `.env`.
3. Replace both password placeholders.
4. Validate configuration: `docker compose config`.
5. Start: `docker compose up --build -d`.
6. Inspect: `docker compose ps` and `docker compose logs -f core-api`.
7. Stop: `docker compose down`. Persistent volumes remain.
8. To remove local DB/cache data intentionally: `docker compose down -v` (destructive).

Services bind to loopback for local development. Do not expose PostgreSQL or Redis publicly.
