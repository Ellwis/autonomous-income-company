# ADR-0002: Separate Python Agent Runtime

- Status: Accepted
- Date: 2026-12-12

## Decision
Use a separate Python runtime for agent workflows. Add LangGraph in Phase 4. Java Core remains authoritative for permissions, budgets and domain state. Java/Python messages use versioned contracts.
