# Initial Threat Model

| Threat | Primary mitigation | Phase |
|---|---|---|
| Prompt injection | Treat external content as untrusted; Core-owned tool allowlist; input/output schema validation | 1 onward |
| Secret leakage | Secret store/env injection; redaction; no secrets in prompts/logs | 1 onward |
| Unauthorized dashboard/API access | TEMPORARILY UNPROTECTED: Core API authentication and Runtime service-token authentication are disabled by default at owner request. Do not expose services publicly. Restore authentication before any public/production deployment. | Temporary development override |
| Duplicate external action | Idempotency key and operation ledger | 3, 8 |
| Malicious generated code | Isolated non-root sandbox, resource/network limits, no secrets | 7, 11 |
| SSRF/browser pivot | Domain allowlist; block loopback, link-local and private ranges | 4, 7 |
| Financial manipulation | Deterministic ledger; source evidence; append-only/reversal | 9 |
| Wallet compromise | Watch-only; no private key/signing capability | 9 |
| Budget exhaustion | Per-agent timeout/concurrency and input/output bounds; full LLM token/cost ledger and day/month kill switch remain future work | 1 onward |
| Agent privilege escalation | Core-owned Registry, explicit tool allowlist, permission grants and risk ceiling | 1 onward |
| Cross-agent memory leakage | Private memory scoped by agent key; shared memory requires explicit grant | 1 onward |
| Runtime service impersonation | TEMPORARILY UNPROTECTED: Runtime service-token validation is disabled by default; re-enable with AIC_AGENT_RUNTIME_AUTH_ENABLED=true and configure AIC_AGENT_RUNTIME_TOKEN before deployment. | Temporary development override |

## Non-negotiable controls
- Do not bypass KYC, CAPTCHA, geographic restrictions, rate limits, anti-fraud controls or platform terms.
- Never store seed phrases or private keys.
- Do not allow agents to grant permissions or raise budgets.
- Sensitive actions require owner approval and audit.

## Temporary security override

Core API authentication is disabled by default (`AIC_SECURITY_ENABLED=false`) and Agent Runtime service-token validation is disabled by default (`AIC_AGENT_RUNTIME_AUTH_ENABLED=false`). This is an intentional temporary development-only state. The API and Runtime must remain bound to localhost/private networks and must not be exposed to the public internet. Restore both controls and complete the pending CSRF/session-revocation/security review before any public or production deployment.
