# Initial Threat Model

| Threat | Primary mitigation | Phase |
|---|---|---|
| Prompt injection | Treat external content as untrusted; tool allowlist; schema validation | 4–6 |
| Secret leakage | Secret store/env injection; redaction; no secrets in prompts/logs | 1 onward |
| Unauthorized dashboard/API access | Server-side auth, RBAC, MFA, rate limits, audit | 2 |
| Duplicate external action | Idempotency key and operation ledger | 3, 8 |
| Malicious generated code | Isolated non-root sandbox, resource/network limits, no secrets | 7, 11 |
| SSRF/browser pivot | Domain allowlist; block loopback, link-local and private ranges | 4, 7 |
| Financial manipulation | Deterministic ledger; source evidence; append-only/reversal | 9 |
| Wallet compromise | Watch-only; no private key/signing capability | 9 |
| Budget exhaustion | Server-side task/agent/day/month budgets and kill switch | 4 onward |

## Non-negotiable controls
- Do not bypass KYC, CAPTCHA, geographic restrictions, rate limits, anti-fraud controls or platform terms.
- Never store seed phrases or private keys.
- Do not allow agents to grant permissions or raise budgets.
- Sensitive actions require owner approval and audit.
