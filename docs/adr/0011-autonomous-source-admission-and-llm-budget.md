# ADR 0011: Actual-income first; fail-closed source admission and LLM spend

Status: accepted for development branch; no production deployment requested.

The owner's 2026-12-12 directive supersedes the old freelance/work-alert focus. Job feeds are report-only, scheduled discovery defaults off, eligibility is unknown without explicit country inclusion, model rankings are validated and scored before truncation. A template/dry-run plan cannot return execution success without a real connector. Wallet stays watch-only and unmatched deposits are not business income.

The trusted Python gateway reserves conservative input/output bounds via an authenticated Core endpoint before calling a model. PostgreSQL advisory transaction locking serializes all reservations; actual provider usage is priced in Core with explicitly configured per-model rates. Missing usage leaves the full reservation charged against caps; it is not a verified bill. No prompts or secrets enter this ledger. Unknown rates, missing authentication, exhausted caps, or global stop prevent calls. The per-task budget scope is the authenticated Core task UUID (including retries) or scout run UUID; manual API requests have an isolated invocation UUID. Provider-reported usage exceeding reservation blocks later calls pending reconciliation.

Source admission requires fresh evidence for all five criteria plus positive numerical unit economics; no LLM can activate a source. Evidence is stored in PostgreSQL and the versioned research review. No source is activated by this migration. Existing historical income is retained, but excluded from the verified-matched receipt KPI until independently reconciled. Hosting/non-USD/unknown fees must be recorded before true net can be reported; report separates known net and unresolved charges.

Live database already has V15 from the rolled-back sales phase. Retain its exact SQL to preserve Flyway validation; no old migration edited. V16+ are new. Branch and test only. Both security flags default enabled in new deployment configuration; existing runtime remains untouched pending explicit deploy approval.

Phase 1 found no qualifying source. Phase 2/3/4 must not begin.
