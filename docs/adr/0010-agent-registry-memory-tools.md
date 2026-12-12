# ADR-0010: Core-Owned Agent Registry, Memory and Tool Gateway

- Status: Accepted
- Date: 2026-12-12

## Context

AIC needs independent specialist agents without granting model prompts authority over system permissions. Agent identity, workflow selection, schemas, tool permissions, execution limits and durable memory must be enforced by trusted application code. The system is a single-VPS modular monolith with a separate Python workflow runtime.

## Decision

- PostgreSQL `aic_agents` is the authoritative Agent Registry. Each definition stores a unique key, version, workflow key, config, input/output JSON schemas, tool allowlist, permission grants, risk ceiling, timeout, concurrency limit, token/input-output budget and status.
- PostgreSQL `aic_agent_workflows` is the handler catalogue. The Core only accepts messages for agents whose workflow key is registered and ACTIVE; legacy role rows without a handler cannot be executed through the new Orchestrator.
- The Core Agent Orchestrator is the only supported entry point for specialist message submission. It validates the agent's input schema, assigns correlation and idempotency IDs, writes a versioned message record and enqueues an `EXECUTE_AGENT` task in the same PostgreSQL transaction.
- Java Core remains authoritative for agent enablement, tool allowlists, permission grants, risk ceilings, approval policy, execution limits and durable task/message state.
- Python Agent Runtime receives a versioned structured message and routes it to a distinct workflow handler. Phase 1 handlers are deterministic specialist foundations; they do not all call one shared LLM. LLM-powered multi-step workflows are future work.
- The Execution Agent is disabled. No wallet signing, payment, account creation, marketplace submission, filesystem or shell execution is enabled through this foundation.
- PostgreSQL stores agent memories by owner, category, namespace, visibility and optional expiry. Retrieval uses PostgreSQL full-text ranking, and private memories are visible only to their owning agent. Shared memories require an explicit `MEMORY_READ_SHARED` grant.
- The Tool Registry stores input/output schemas, required permissions, risk, timeout and availability. Tool invocation is routed through one Core gateway that checks the agent's allowlist and permission grants, validates input/output, applies risk policy and records an audit event.
- Only memory search/store and read-only opportunity lookup executors are enabled in Phase 1. Finance summary and task creation tools remain PLANNED.
- Structured agent execution uses a Core-to-Runtime shared token in production. Runtime health remains separately exposed for readiness checks.

## Consequences

- Agent definitions and permissions are data-backed and inspectable; the model cannot create or grant itself tools.
- New agents require a workflow key, schema, permission profile and tests; adding a database row alone does not create an operational workflow.
- Private memory is isolated by agent key. Shared memory is opt-in through an explicit permission grant.
- Tool metadata does not imply an enabled executor. A tool with status PLANNED cannot be invoked.
- Deterministic Phase 1 workflows establish contracts and routing, not autonomous income-generation capability.
- Legacy Runtime analysis/scout routes still rely on private network isolation; full service-token enforcement across those routes remains a security-hardening task.
