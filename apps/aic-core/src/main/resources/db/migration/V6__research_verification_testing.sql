CREATE TABLE IF NOT EXISTS aic_research_reports (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    opportunity_id UUID NOT NULL REFERENCES aic_opportunities(id) ON DELETE CASCADE,
    platform_name VARCHAR(160) NOT NULL,
    official_terms_url TEXT,
    payout_evidence_url TEXT,
    payment_method VARCHAR(120),
    country_code VARCHAR(8),
    country_eligible BOOLEAN NOT NULL DEFAULT FALSE,
    terms_reviewed BOOLEAN NOT NULL DEFAULT FALSE,
    automation_policy VARCHAR(40) NOT NULL DEFAULT 'MANUAL_ONLY',
    capital_required NUMERIC(18,8) NOT NULL DEFAULT 0 CHECK (capital_required >= 0),
    risk_score INTEGER NOT NULL DEFAULT 50 CHECK (risk_score BETWEEN 0 AND 100),
    notes TEXT NOT NULL,
    researched_by VARCHAR(320) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_aic_research_opportunity ON aic_research_reports(opportunity_id, created_at DESC);

CREATE TABLE IF NOT EXISTS aic_verifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    opportunity_id UUID NOT NULL REFERENCES aic_opportunities(id) ON DELETE CASCADE,
    research_report_id UUID NOT NULL REFERENCES aic_research_reports(id),
    result VARCHAR(24) NOT NULL,
    risk_score INTEGER NOT NULL CHECK (risk_score BETWEEN 0 AND 100),
    independent_payment_evidence BOOLEAN NOT NULL DEFAULT FALSE,
    eligibility_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    terms_reviewed BOOLEAN NOT NULL DEFAULT FALSE,
    capital_free BOOLEAN NOT NULL DEFAULT FALSE,
    reason TEXT NOT NULL,
    verified_by VARCHAR(320) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_aic_verification_opportunity ON aic_verifications(opportunity_id, created_at DESC);

CREATE TABLE IF NOT EXISTS aic_opportunity_tests (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    opportunity_id UUID NOT NULL REFERENCES aic_opportunities(id) ON DELETE CASCADE,
    test_type VARCHAR(80) NOT NULL,
    status VARCHAR(24) NOT NULL,
    passed BOOLEAN NOT NULL,
    test_notes TEXT NOT NULL,
    actual_cost NUMERIC(18,8) NOT NULL DEFAULT 0 CHECK (actual_cost >= 0),
    actual_hours NUMERIC(10,2) NOT NULL DEFAULT 0 CHECK (actual_hours >= 0),
    tested_by VARCHAR(320) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_aic_opportunity_test ON aic_opportunity_tests(opportunity_id, created_at DESC);
