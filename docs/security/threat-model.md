# Initial Threat Model

| Threat | Primary mitigation | Phase |
|---|---|---|
| Prompt injection | Treat external content as untrusted; Core-owned tool allowlist; input/output schema validation | 1 onward |
| Secret leakage | Secret store/env injection; redaction; no secrets in prompts/logs | 1 onward |
| Unauthorized dashboard/API access | Owner session, MFA, rate limits, audit; CSRF and session revocation hardening remain outstanding | 1 onward |
| Duplicate external action | Idempotency key and operation ledger | 3, 8 |
| Malicious generated code | Isolated non-root sandbox, resource/network limits, no secrets | 7, 11 |
| SSRF/browser pivot | Domain allowlist; block loopback, link-local and private ranges | 4, 7 |
| Financial manipulation | Deterministic ledger; source evidence; append-only/reversal | 9 |
| Wallet compromise | Watch-only; no private key/signing capability | 9 |
| Budget exhaustion | Per-agent timeout/concurrency and input/output bounds; full LLM token/cost ledger and day/month kill switch remain future work | 1 onward |
| Agent privilege escalation | Core-owned Registry, explicit tool allowlist, permission grants and risk ceiling | 1 onward |
| Cross-agent memory leakage | Private memory scoped by agent key; shared memory requires explicit grant | 1 onward |
| Runtime service impersonation | Shared Core-to-Runtime token for structured agent execution; legacy routes still pending | 1 onward |

## Non-negotiable controls
- Do not bypass KYC, CAPTCHA, geographic restrictions, rate limits, anti-fraud controls or platform terms.
- Never store seed phrases or private keys.
- Do not allow agents to grant permissions or raise budgets.
- Sensitive actions require owner approval and audit.
