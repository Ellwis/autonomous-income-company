# AIC — Phase 3 Integrations

**Status:** Implemented in source code; V14 is validated in disposable PostgreSQL tests only. The local application database has not been migrated and no service has been restarted.

## Opportunity sources

The Scout can now collect from four public feeds:

| Source | Connector | Status | Notes |
|---|---|---|---|
| Remotive | Public API | Enabled | Existing feed; original listing URL is preserved. |
| Himalayas | Public search API (`/jobs/api/search`) | Enabled after V14 | Searches by skill and `country=IR`, preserves the API `applicationLink` unchanged, filters expired jobs and checks country/timezone restrictions. Attribution is required. |
| Remote OK | Public API | Enabled after V14 | Original listing URL is preserved; Remote OK attribution/link-back requirement is retained. |
| Arbeitnow | Public API | Disabled by default | Must be separately approved by owner after terms review. |

Himalayas and Remote OK are remote-job feeds, not full freelance marketplaces. They do not submit bids or create marketplace orders.

### Marketplace eligibility and API access

- Upwork and Freelancer.com are marked restricted for the owner's stated Iran location and are not integrated. AIC does not scrape these sites or attempt to bypass regional restrictions.
- Fiverr remains `PENDING` and disabled. A production connector requires a Fiverr-approved developer application, OAuth credentials and confirmation that the requested API scopes support the intended workflow. No credentials were supplied, so no account access is attempted.
- The source registry exposes enablement and terms-review state through `GET /api/v1/opportunity-sources` and `PUT /api/v1/opportunity-sources/{sourceKey}/policy`.

## Independent opportunity research

- Runtime endpoint: `POST /v1/research/opportunity`.
- Core endpoint: `POST /api/v1/opportunities/{id}/research/auto`.
- Uses Tavily Search to find independent company, terms, payment and country-eligibility sources; up to eight HTTPS results are stored with attribution.
- Results are persisted in `aic_research_runs` and added as `OTHER` evidence with status `UNVERIFIED`.
- Search result text is treated as untrusted input. The LLM is instructed not to follow embedded instructions and not to infer country eligibility or payment proof.
- No result is automatically marked verified. The owner must review evidence and make the verification decision.
- Configure `TAVILY_API_KEY` in the local `.env` and pass it to the Agent Runtime container. Without it, the API reports `503` rather than pretending that research was performed.

## MetaMask and on-chain finance

### Wallet ownership

1. The dashboard requests the public account from the MetaMask EIP-1193 provider.
2. Core issues a random five-minute challenge.
3. MetaMask signs the challenge with `personal_sign` (EIP-191).
4. Core recovers the signer address and checks it against the requested public address.
5. The challenge is consumed once and the wallet is marked verified.

A signature proves address ownership only. AIC never receives a seed phrase or private key and cannot silently sign a transaction.

### Incoming funds

- Existing native-coin indexing remains read-only and now waits for the configured confirmation depth.
- ERC-20 incoming `Transfer` events can be indexed for explicitly allowlisted token contracts.
- Configure tokens as comma-separated entries in `AIC_EVM_TOKENS`:
  `chainId:contractAddress:symbol:decimals`
- Example format only: `11155111:0x...:USDC:6`.
- Detected transfers are not automatically treated as income. The owner clicks **Record income** after checking the transaction. This creates a single `METAMASK` payment record and a `RECEIVED` income-ledger entry; retries are idempotent.

### Outgoing native-coin transfers

- The Execution Engine supports an explicit `WALLET_NATIVE_TRANSFER` plan through MetaMask.
- The plan must be created and approved by the owner in AIC.
- MetaMask independently asks the owner to approve the exact transaction.
- Core verifies the transaction hash against the approved sender, recipient, value and chain through the configured RPC endpoint.
- A later receipt check marks it `CONFIRMED` or `REVERTED`.
- Only native EVM coin transfers are supported by this first live adapter. Outgoing transfers are disabled by default (`AIC_WALLET_TRANSFER_ENABLED=false`) and the default allowed-chain list contains testnets only (`11155111,80002,84532`). Enable the feature only after a successful Sepolia drill. ERC-20 outgoing transfers, automatic marketplace bids, client messages and contract interactions remain disabled.
- Configure `EVM_RPC_URLS`, `BLOCKCHAIN_ENABLED=true`, `BLOCKCHAIN_CONFIRMATIONS` and (for ERC-20 indexing) `AIC_EVM_TOKENS` before enabling scanning. The first configured RPC URL must match the connected wallet's chain.

## Automatic self-improvement

- Daily review runs at 03:15 UTC; the owner can also trigger it manually.
- At least five outcomes in the last 30 days are required before an agent's behavior profile is updated.
- Profiles are versioned and recorded in `aic_agent_behavior_changes` with evidence metrics.
- Current automatic adjustment is deliberately narrow: strategy-scoring fit/risk weights and effort penalty. The Strategy Agent receives the current profile at task execution and uses it when ranking candidates.
- The learning engine does not modify system prompts, agent permissions, tools, secrets, budgets, concurrency, model access or execution status.
- Owner-visible endpoints: `GET /api/v1/agents/learning/profiles` and `POST /api/v1/agents/learning/review`.

## Environment variables

```dotenv
TAVILY_API_KEY=
EVM_RPC_URLS=
BLOCKCHAIN_ENABLED=false
BLOCKCHAIN_CONFIRMATIONS=12
AIC_EVM_TOKENS=
AIC_WALLET_TRANSFER_ENABLED=false
AIC_WALLET_ALLOWED_CHAIN_IDS=11155111,80002,84532
AIC_SCOUT_HIMALAYAS_ENABLED=true
AIC_SCOUT_REMOTEOK_ENABLED=true
```

Keep API keys in the local `.env` only; never commit them. Do not send API secrets or wallet credentials through chat.

## Remaining external prerequisites

1. Add a valid Tavily API key to enable independent research.
2. Configure a trusted RPC endpoint for the selected EVM network.
3. Configure exact ERC-20 contract addresses and decimals for the selected chain if token indexing is needed.
4. Fiverr requires platform approval and credentials; the connector remains disabled until that prerequisite is met.
5. Upwork and Freelancer.com are not available for the owner's stated location under their current official country restrictions.

## Database and release safety

- Migration V14 creates wallet challenges, research runs, behavior profiles, token-index metadata and native-transfer tracking fields; it also seeds the additional source policies.
- V14 has been exercised against a disposable PostgreSQL 17 database as part of the test suite.
- Do not expose the current local API configuration publicly; the global API authentication toggle is still disabled in the existing local setup.
- This implementation has not applied V14 to the local application database, restarted services, committed changes or pushed to Git.
