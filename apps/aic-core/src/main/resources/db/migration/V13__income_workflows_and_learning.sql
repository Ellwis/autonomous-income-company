CREATE TABLE IF NOT EXISTS aic_opportunity_sources (
    source_key VARCHAR(80) PRIMARY KEY,
    display_name VARCHAR(160) NOT NULL,
    connector_key VARCHAR(100) NOT NULL,
    base_url TEXT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    terms_review_status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    terms_reviewed_at TIMESTAMPTZ,
    terms_reviewed_by VARCHAR(320),
    last_scan_at TIMESTAMPTZ,
    last_scan_status VARCHAR(24),
    config_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_aic_source_terms CHECK (terms_review_status IN ('PENDING','APPROVED','REJECTED'))
);

INSERT INTO aic_opportunity_sources(source_key,display_name,connector_key,base_url,enabled,terms_review_status,config_json)
VALUES
 ('REMOTIVE','Remotive','REMOTIVE','https://remotive.com/api/remote-jobs',TRUE,'APPROVED','{"maxReadsPerDay":4,"requiresCountryVerification":true}'::jsonb),
 ('ARBEITNOW','Arbeitnow','ARBEITNOW','https://www.arbeitnow.com/api/job-board-api',FALSE,'PENDING','{"requiresCommercialTermsReview":true}'::jsonb)
ON CONFLICT (source_key) DO NOTHING;
UPDATE aic_opportunity_sources SET terms_reviewed_at=now(),terms_reviewed_by='AIC_BASELINE' WHERE source_key='REMOTIVE' AND terms_review_status='APPROVED' AND terms_reviewed_at IS NULL;

CREATE TABLE IF NOT EXISTS aic_opportunity_evidence (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    opportunity_id UUID NOT NULL REFERENCES aic_opportunities(id) ON DELETE CASCADE,
    evidence_type VARCHAR(40) NOT NULL,
    source_name VARCHAR(160) NOT NULL,
    source_url TEXT NOT NULL,
    excerpt TEXT NOT NULL,
    content_hash VARCHAR(64),
    verification_status VARCHAR(24) NOT NULL DEFAULT 'UNVERIFIED',
    verification_note TEXT,
    verified_by VARCHAR(320),
    verified_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_aic_evidence_type CHECK (evidence_type IN ('OFFICIAL_TERMS','PAYOUT_PROOF','ELIGIBILITY','CLIENT_IDENTITY','SCOPE','OTHER')),
    CONSTRAINT chk_aic_evidence_status CHECK (verification_status IN ('UNVERIFIED','VERIFIED','REJECTED'))
);
CREATE INDEX IF NOT EXISTS idx_aic_opportunity_evidence_opportunity ON aic_opportunity_evidence(opportunity_id, created_at DESC);

CREATE TABLE IF NOT EXISTS aic_execution_plans (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    opportunity_id UUID REFERENCES aic_opportunities(id),
    project_id UUID REFERENCES aic_projects(id),
    action_type VARCHAR(60) NOT NULL,
    adapter_key VARCHAR(100) NOT NULL DEFAULT 'DRY_RUN',
    input_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(24) NOT NULL DEFAULT 'PLANNED',
    approval_id UUID REFERENCES aic_approvals(id),
    idempotency_key VARCHAR(200) NOT NULL UNIQUE,
    request_hash VARCHAR(64) NOT NULL,
    dry_run BOOLEAN NOT NULL DEFAULT TRUE,
    side_effects_performed BOOLEAN NOT NULL DEFAULT FALSE,
    result_json JSONB,
    created_by VARCHAR(320) NOT NULL,
    approved_by VARCHAR(320),
    approved_at TIMESTAMPTZ,
    executed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_aic_execution_status CHECK (status IN ('PLANNED','APPROVAL_PENDING','APPROVED','DRY_RUN_COMPLETED','BLOCKED','FAILED')),
    CONSTRAINT chk_aic_execution_no_side_effect CHECK (side_effects_performed = FALSE)
);
CREATE INDEX IF NOT EXISTS idx_aic_execution_plans_status ON aic_execution_plans(status, created_at DESC);

CREATE TABLE IF NOT EXISTS aic_payment_records (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID REFERENCES aic_projects(id),
    opportunity_id UUID REFERENCES aic_opportunities(id),
    provider VARCHAR(120) NOT NULL,
    provider_reference VARCHAR(240),
    idempotency_key VARCHAR(200) NOT NULL UNIQUE,
    request_hash VARCHAR(64) NOT NULL,
    amount NUMERIC(18,8) NOT NULL CHECK (amount > 0),
    currency VARCHAR(8) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    evidence_url TEXT,
    evidence_note TEXT,
    income_record_id UUID REFERENCES aic_income_records(id),
    received_at TIMESTAMPTZ,
    created_by VARCHAR(320) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_aic_payment_status CHECK (status IN ('PENDING','CONFIRMED','RECEIVED','REJECTED','DISPUTED'))
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_aic_payment_provider_reference
    ON aic_payment_records(provider, provider_reference) WHERE provider_reference IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_aic_payment_status ON aic_payment_records(status, created_at DESC);

CREATE TABLE IF NOT EXISTS aic_agent_outcomes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_key VARCHAR(80) NOT NULL REFERENCES aic_agents(agent_key),
    task_id UUID REFERENCES aic_agent_tasks(id),
    outcome_type VARCHAR(32) NOT NULL,
    expected_result TEXT,
    actual_result TEXT NOT NULL,
    quality_score INTEGER NOT NULL CHECK (quality_score BETWEEN 0 AND 100),
    owner_feedback TEXT,
    evidence_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    recorded_by VARCHAR(320) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_aic_outcome_type CHECK (outcome_type IN ('SUCCESS','PARTIAL','FAILURE','CANCELLED'))
);
CREATE INDEX IF NOT EXISTS idx_aic_agent_outcomes_agent_created ON aic_agent_outcomes(agent_key, created_at DESC);
