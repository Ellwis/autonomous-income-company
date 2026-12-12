# AIC — Initial Income Workflow Capabilities

**Status:** Implemented in code; not deployed. Database migration V13 is tested against a disposable PostgreSQL 17 database. The local application database is not migrated by this change.

## End-to-end lifecycle

```text
Approved source registry
        ↓
Opportunity Scout → attributed opportunity
        ↓
Research report + evidence records
        ↓
Independent evidence review + eligibility/risk gates
        ↓
Sandbox/test record + owner approval
        ↓
Execution plan → owner approval → DRY RUN
        ↓
Payment expectation → receipt evidence → RECEIVED income ledger
        ↓
Agent outcome records → evidence-based improvement proposals
```

## 1. Opportunity Ecosystem

- `aic_opportunity_sources` is the source registry. It records connector key, enablement, terms review, scan status and source configuration.
- Remotive is seeded as the currently approved public connector. Arbeitnow is disabled until its commercial terms are reviewed and explicitly approved.
- Core now sends only enabled sources with `terms_review_status=APPROVED` to Agent Runtime. Runtime source selection follows that allowlist.
- Existing source-host allowlisting, HTTPS-only URLs, canonical URL deduplication and the six-hour scan cooldown remain in force.
- Source policy API: `GET /api/v1/opportunity-sources`, `PUT /api/v1/opportunity-sources/{sourceKey}/policy`.

## 2. Research & Validation

- Research reports remain versioned records attached to an opportunity.
- Evidence can be recorded by type: `OFFICIAL_TERMS`, `PAYOUT_PROOF`, `ELIGIBILITY`, `CLIENT_IDENTITY`, `SCOPE`, `OTHER`.
- Evidence URLs must be HTTPS. New evidence starts as `UNVERIFIED`; an owner must explicitly mark it `VERIFIED` or `REJECTED` with a note.
- Passing the opportunity verification gate now requires verified evidence records for official terms, payout proof and country eligibility, in addition to the existing capital, risk and eligibility checks.
- APIs: `POST /api/v1/opportunities/{id}/evidence`, `GET /api/v1/opportunities/{id}/evidence`, `POST /api/v1/opportunity-evidence/{evidenceId}/decision`.
- Evidence is owner-reviewed, not automatically fetched or cryptographically authenticated. A URL and a manual verification decision are not proof that a provider paid.

## 3. Execution Engine

- Execution plans are durable, tied to an opportunity or project, and protected by an idempotency key plus request fingerprint.
- An opportunity must have passed testing before an execution plan can be created.
- State path: `PLANNED → APPROVED → DRY_RUN_COMPLETED`.
- Owner approval is required before a dry run. Repeated run requests replay the completed dry-run result.
- `side_effects_performed` is constrained to `FALSE`. No browser, marketplace, client, payment or external account action is performed.
- APIs: `POST /api/v1/execution-plans`, `GET /api/v1/execution-plans`, `POST /api/v1/execution-plans/{id}/approve`, `POST /api/v1/execution-plans/{id}/run`.

## 4. Payment & Finance

- Payment records track expected payments separately from the income ledger.
- A payment is not counted as realized income while `PENDING` or `CONFIRMED`.
- An owner can record it as `RECEIVED` only with a provider reference, HTTPS receipt-evidence URL and explanatory note. The same transaction creates one `RECEIVED` income record in the existing ledger.
- Payment creation uses idempotency keys and request fingerprints; receipt retries with the same provider reference and evidence URL are safe. Reusing a key with a different payload is rejected.
- APIs: `POST /api/v1/finance/payments`, `GET /api/v1/finance/payments`, `POST /api/v1/finance/payments/{id}/confirm`, `POST /api/v1/finance/payments/{id}/receive`.
- No payment processor, bank, exchange, withdrawal or payout API is connected. Receipt status is owner-recorded evidence, not provider webhooks or automatic bank reconciliation.

## 5. Self-Improvement

- Owners can record evaluated outcomes per agent, optionally tied to a task, with expected/actual result, quality score, feedback and evidence.
- A 30-day review computes task outcome metrics and creates reliability/quality recommendations when at least three outcomes exist and evidence indicates a problem.
- Duplicate active recommendations are suppressed for 30 days.
- Recommendations remain `PROPOSED`; they do not automatically change prompts, models, permissions, budgets, concurrency or agent status.
- APIs: `POST /api/v1/agents/learning/outcomes`, `GET /api/v1/agents/learning/outcomes`, `POST /api/v1/agents/learning/review`. Existing owner decision API remains under `/api/v1/agents/optimization-recommendations/{id}/decision`.

## Safety boundaries

- New mutation and sensitive read endpoints require an authenticated `ROLE_OWNER`, even while the global API security toggle is disabled for local development.
- Global Core API and legacy Agent Runtime authentication are still disabled by the existing development configuration. Do not expose the stack publicly.
- External execution remains disabled. No private keys, seed phrases, payment credentials or platform credentials are accepted by these workflows.
- The source registry, evidence review and payment receipt endpoints are initial manual control surfaces; they are not autonomous verification integrations.

## Verification

- Java Core: full Maven test suite, including new integration coverage for source policy, evidence review, dry-run execution, payment ledger behavior and agent learning.
- Agent Runtime: Python pytest suite, including source allowlist enforcement.
- Tests use a disposable PostgreSQL 17 database. V13 is not applied to the user's existing local application database by this implementation.
