ALTER TABLE aic_agent_tasks ADD COLUMN IF NOT EXISTS request_hash VARCHAR(64);
ALTER TABLE aic_agent_tasks ADD COLUMN IF NOT EXISTS available_at TIMESTAMPTZ NOT NULL DEFAULT now();

CREATE TABLE IF NOT EXISTS aic_login_attempts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email VARCHAR(320) NOT NULL,
    remote_ip VARCHAR(64) NOT NULL,
    succeeded BOOLEAN NOT NULL DEFAULT FALSE,
    attempted_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_aic_login_attempts_ip_time ON aic_login_attempts(remote_ip, attempted_at DESC);
CREATE INDEX IF NOT EXISTS idx_aic_login_attempts_email_time ON aic_login_attempts(email, attempted_at DESC);

CREATE TABLE IF NOT EXISTS aic_optimization_recommendations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_key VARCHAR(80) REFERENCES aic_agents(agent_key),
    recommendation_type VARCHAR(80) NOT NULL,
    title VARCHAR(240) NOT NULL,
    rationale TEXT NOT NULL,
    evidence_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(24) NOT NULL DEFAULT 'PROPOSED',
    owner_note TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    decided_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_aic_optimization_status ON aic_optimization_recommendations(status, created_at DESC);

CREATE TABLE IF NOT EXISTS aic_engineering_issues (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title VARCHAR(300) NOT NULL,
    description TEXT NOT NULL,
    severity VARCHAR(16) NOT NULL DEFAULT 'MEDIUM',
    category VARCHAR(80) NOT NULL DEFAULT 'BUG',
    repository VARCHAR(300),
    file_path VARCHAR(1000),
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN',
    created_by VARCHAR(320) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_aic_engineering_issues_status ON aic_engineering_issues(status, severity, created_at DESC);

CREATE TABLE IF NOT EXISTS aic_code_change_plans (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    issue_id UUID NOT NULL REFERENCES aic_engineering_issues(id),
    proposed_change TEXT NOT NULL,
    test_plan TEXT NOT NULL,
    risk_assessment TEXT NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS aic_git_operations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    issue_id UUID REFERENCES aic_engineering_issues(id),
    repository VARCHAR(300) NOT NULL,
    operation VARCHAR(40) NOT NULL,
    branch_name VARCHAR(240),
    pull_request_url TEXT,
    status VARCHAR(24) NOT NULL DEFAULT 'PLANNED',
    result_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS aic_token_registry (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    chain_id BIGINT NOT NULL,
    contract_address VARCHAR(80) NOT NULL,
    symbol VARCHAR(20) NOT NULL,
    decimals INTEGER NOT NULL,
    verified BOOLEAN NOT NULL DEFAULT FALSE,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE(chain_id, contract_address)
);

CREATE TABLE IF NOT EXISTS aic_exchange_rates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    base_currency VARCHAR(8) NOT NULL,
    quote_currency VARCHAR(8) NOT NULL,
    rate NUMERIC(38,18) NOT NULL CHECK(rate > 0),
    source VARCHAR(120) NOT NULL,
    observed_at TIMESTAMPTZ NOT NULL,
    UNIQUE(base_currency, quote_currency, source, observed_at)
);
