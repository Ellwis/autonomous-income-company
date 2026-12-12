-- Additional public opportunity feeds with explicit attribution requirements.
INSERT INTO aic_opportunity_sources(source_key,display_name,connector_key,base_url,enabled,terms_review_status,config_json)
VALUES
 ('HIMALAYAS','Himalayas','HIMALAYAS','https://himalayas.app/jobs/api',TRUE,'APPROVED','{"attributionRequired":true,"applicationLinkMustBePreserved":true,"cacheHours":1}'::jsonb),
 ('REMOTEOK','Remote OK','REMOTEOK','https://remoteok.com/api',TRUE,'APPROVED','{"attributionRequired":true,"linkFollowRequired":true,"cacheHours":6}'::jsonb),
 ('UPWORK','Upwork','UPWORK','https://www.upwork.com/developer',FALSE,'REJECTED','{"reason":"Platform eligibility restrictions apply to users located in Iran; no scraping or circumvention is permitted."}'::jsonb),
 ('FIVERR','Fiverr','FIVERR','https://www.fiverr.com/docs',FALSE,'PENDING','{"requiresApprovedDeveloperApp":true,"requiresOAuth":true}'::jsonb),
 ('FREELANCER','Freelancer.com','FREELANCER','https://developers.freelancer.com/',FALSE,'REJECTED','{"reason":"Official country restrictions exclude individuals and entities located in Iran."}'::jsonb)
ON CONFLICT (source_key) DO NOTHING;
UPDATE aic_opportunity_sources SET terms_reviewed_at=now(),terms_reviewed_by='AIC_OFFICIAL_API_TERMS_REVIEW'
WHERE source_key IN ('HIMALAYAS','REMOTEOK') AND terms_review_status='APPROVED' AND terms_reviewed_at IS NULL;

-- Wallet connection is proven by a one-time personal_sign challenge. No private key is stored.
ALTER TABLE aic_wallet_config ADD COLUMN IF NOT EXISTS ownership_verified_at TIMESTAMPTZ;
ALTER TABLE aic_wallet_config ADD COLUMN IF NOT EXISTS wallet_provider VARCHAR(40) NOT NULL DEFAULT 'MANUAL';
CREATE TABLE IF NOT EXISTS aic_wallet_challenges (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    wallet_address VARCHAR(80) NOT NULL,
    challenge_message TEXT NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_aic_wallet_challenges_expiry ON aic_wallet_challenges(expires_at);

-- Native wallet transactions initiated by the owner through MetaMask after a plan is approved.
ALTER TABLE aic_execution_plans ADD COLUMN IF NOT EXISTS tx_hash VARCHAR(80);
ALTER TABLE aic_execution_plans ADD COLUMN IF NOT EXISTS chain_id BIGINT;
ALTER TABLE aic_execution_plans ADD COLUMN IF NOT EXISTS from_address VARCHAR(80);
ALTER TABLE aic_execution_plans ADD COLUMN IF NOT EXISTS to_address VARCHAR(80);
ALTER TABLE aic_execution_plans ADD COLUMN IF NOT EXISTS value_wei NUMERIC(78,0);
ALTER TABLE aic_execution_plans ADD COLUMN IF NOT EXISTS submitted_at TIMESTAMPTZ;
ALTER TABLE aic_execution_plans DROP CONSTRAINT IF EXISTS chk_aic_execution_status;
ALTER TABLE aic_execution_plans ADD CONSTRAINT chk_aic_execution_status
    CHECK (status IN ('PLANNED','APPROVAL_PENDING','APPROVED','DRY_RUN_COMPLETED','SUBMITTED','CONFIRMED','REVERTED','FAILED','BLOCKED'));
ALTER TABLE aic_execution_plans DROP CONSTRAINT IF EXISTS chk_aic_execution_no_side_effect;
ALTER TABLE aic_execution_plans ADD CONSTRAINT chk_aic_execution_side_effect_policy
    CHECK (side_effects_performed = (status IN ('SUBMITTED','CONFIRMED','REVERTED')));
CREATE UNIQUE INDEX IF NOT EXISTS uq_aic_execution_tx_hash ON aic_execution_plans(tx_hash) WHERE tx_hash IS NOT NULL;

-- Preserve full EVM precision in the realized-income and payment ledgers (up to 18 decimals).
ALTER TABLE aic_income_records ALTER COLUMN amount TYPE NUMERIC(38,18);
ALTER TABLE aic_payment_records ALTER COLUMN amount TYPE NUMERIC(38,18);

-- ERC-20 transfer indexing metadata. Token contracts are still allowlisted through environment config.
ALTER TABLE aic_blockchain_transactions ADD COLUMN IF NOT EXISTS token_contract_address VARCHAR(80);
ALTER TABLE aic_blockchain_transactions ADD COLUMN IF NOT EXISTS token_decimals INTEGER;

-- Bounded, versioned agent behavior profiles. Security permissions and budgets are deliberately excluded.
CREATE TABLE IF NOT EXISTS aic_agent_behavior_profiles (
    agent_key VARCHAR(80) PRIMARY KEY REFERENCES aic_agents(agent_key) ON DELETE CASCADE,
    profile_version INTEGER NOT NULL DEFAULT 1,
    guidance_json JSONB NOT NULL DEFAULT '{"rules":[],"strategyWeights":{"fit":0.65,"risk":0.35,"effortPenalty":20}}'::jsonb,
    source_window_days INTEGER NOT NULL DEFAULT 30,
    evidence_count INTEGER NOT NULL DEFAULT 0,
    average_quality NUMERIC(5,2),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by VARCHAR(320) NOT NULL DEFAULT 'AIC_LEARNING_ENGINE'
);
CREATE TABLE IF NOT EXISTS aic_agent_behavior_changes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_key VARCHAR(80) NOT NULL REFERENCES aic_agents(agent_key) ON DELETE CASCADE,
    profile_version INTEGER NOT NULL,
    previous_profile JSONB NOT NULL,
    new_profile JSONB NOT NULL,
    evidence_json JSONB NOT NULL,
    applied_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    applied_by VARCHAR(320) NOT NULL DEFAULT 'AIC_LEARNING_ENGINE'
);
CREATE INDEX IF NOT EXISTS idx_aic_agent_behavior_changes_agent ON aic_agent_behavior_changes(agent_key,applied_at DESC);

CREATE TABLE IF NOT EXISTS aic_research_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    opportunity_id UUID NOT NULL REFERENCES aic_opportunities(id) ON DELETE CASCADE,
    status VARCHAR(24) NOT NULL DEFAULT 'RUNNING',
    provider VARCHAR(40) NOT NULL,
    query_text TEXT NOT NULL,
    sources_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    findings_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    error_summary TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ,
    CONSTRAINT chk_aic_research_run_status CHECK (status IN ('RUNNING','COMPLETED','PARTIAL','FAILED'))
);
CREATE INDEX IF NOT EXISTS idx_aic_research_runs_opportunity ON aic_research_runs(opportunity_id,created_at DESC);

CREATE UNIQUE INDEX IF NOT EXISTS uq_aic_metamask_income_external_reference
    ON aic_income_records(external_reference) WHERE source_name='METAMASK' AND external_reference IS NOT NULL;
