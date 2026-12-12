CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE IF NOT EXISTS aic_users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email VARCHAR(320) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(40) NOT NULL DEFAULT 'OWNER',
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    must_change_password BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS aic_agents (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_key VARCHAR(80) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    department VARCHAR(80) NOT NULL,
    role_description TEXT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    mode VARCHAR(20) NOT NULL DEFAULT 'DEMO',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO aic_agents (agent_key, name, department, role_description) VALUES
 ('CEO_PLANNER','CEO Planner','MANAGEMENT','Plans missions and routes work; cannot grant permissions or raise budgets.'),
 ('WEB_SCOUT','Web Scout','DISCOVERY','Reviews manually supplied opportunity sources and approved feeds.'),
 ('PROJECT_ANALYST','Project Analyst','RESEARCH','Scores project fit, complexity, risk and likely effort.'),
 ('PROPOSAL_WRITER','Proposal Writer','SALES','Drafts platform-compliant proposals for owner review.'),
 ('FINANCE_OBSERVER','Finance Observer','FINANCE','Summarizes recorded income and expenses; read-only.')
ON CONFLICT (agent_key) DO NOTHING;

CREATE TABLE IF NOT EXISTS aic_missions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title VARCHAR(240) NOT NULL,
    description TEXT,
    mission_type VARCHAR(80) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'CREATED',
    created_by UUID REFERENCES aic_users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS aic_agent_tasks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    mission_id UUID REFERENCES aic_missions(id) ON DELETE SET NULL,
    agent_key VARCHAR(80) NOT NULL REFERENCES aic_agents(agent_key),
    task_type VARCHAR(100) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'QUEUED',
    input_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    result_json JSONB,
    error_message TEXT,
    idempotency_key VARCHAR(200) NOT NULL UNIQUE,
    correlation_id UUID NOT NULL DEFAULT gen_random_uuid(),
    attempt_count INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 3,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_aic_tasks_status_created ON aic_agent_tasks(status, created_at);

CREATE TABLE IF NOT EXISTS aic_opportunities (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title VARCHAR(300) NOT NULL,
    description TEXT NOT NULL,
    source_name VARCHAR(120) NOT NULL DEFAULT 'MANUAL',
    source_url TEXT,
    category VARCHAR(80) NOT NULL DEFAULT 'SOFTWARE_DEVELOPMENT',
    currency VARCHAR(8) NOT NULL DEFAULT 'USD',
    budget_min NUMERIC(18,2),
    budget_max NUMERIC(18,2),
    status VARCHAR(40) NOT NULL DEFAULT 'DISCOVERED',
    fit_score INTEGER,
    risk_score INTEGER,
    estimated_hours NUMERIC(10,2),
    analysis_json JSONB,
    proposal_draft TEXT,
    owner_notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_aic_opportunities_status_created ON aic_opportunities(status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_aic_opportunities_category ON aic_opportunities(category);

CREATE TABLE IF NOT EXISTS aic_approvals (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    resource_type VARCHAR(80) NOT NULL,
    resource_id UUID NOT NULL,
    action VARCHAR(80) NOT NULL,
    reason TEXT NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    decision_note TEXT,
    requested_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    decided_at TIMESTAMPTZ,
    decided_by UUID REFERENCES aic_users(id)
);
CREATE INDEX IF NOT EXISTS idx_aic_approvals_status ON aic_approvals(status, requested_at);

CREATE TABLE IF NOT EXISTS aic_projects (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    opportunity_id UUID REFERENCES aic_opportunities(id),
    client_name VARCHAR(200) NOT NULL,
    title VARCHAR(300) NOT NULL,
    description TEXT,
    contract_amount NUMERIC(18,2) NOT NULL DEFAULT 0,
    currency VARCHAR(8) NOT NULL DEFAULT 'USD',
    status VARCHAR(32) NOT NULL DEFAULT 'PLANNING',
    due_date DATE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_aic_projects_status ON aic_projects(status, created_at DESC);

CREATE TABLE IF NOT EXISTS aic_project_tasks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES aic_projects(id) ON DELETE CASCADE,
    title VARCHAR(300) NOT NULL,
    description TEXT,
    status VARCHAR(24) NOT NULL DEFAULT 'TODO',
    priority VARCHAR(16) NOT NULL DEFAULT 'NORMAL',
    estimated_hours NUMERIC(10,2),
    actual_hours NUMERIC(10,2),
    due_date DATE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_aic_project_tasks_project ON aic_project_tasks(project_id, status);

CREATE TABLE IF NOT EXISTS aic_income_records (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID REFERENCES aic_projects(id),
    opportunity_id UUID REFERENCES aic_opportunities(id),
    source_name VARCHAR(160) NOT NULL,
    description TEXT,
    amount NUMERIC(18,8) NOT NULL CHECK (amount >= 0),
    currency VARCHAR(8) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'ESTIMATED',
    external_reference VARCHAR(240),
    received_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_aic_income_status_date ON aic_income_records(status, received_at DESC);

CREATE TABLE IF NOT EXISTS aic_expense_records (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID REFERENCES aic_projects(id),
    category VARCHAR(100) NOT NULL,
    description TEXT,
    amount NUMERIC(18,8) NOT NULL CHECK (amount >= 0),
    currency VARCHAR(8) NOT NULL,
    expense_date TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS aic_email_outbox (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    recipient VARCHAR(320) NOT NULL,
    subject VARCHAR(300) NOT NULL,
    body TEXT NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    last_error TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    sent_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_aic_email_outbox_status ON aic_email_outbox(status, created_at);

CREATE TABLE IF NOT EXISTS aic_audit_log (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor VARCHAR(320) NOT NULL,
    action VARCHAR(120) NOT NULL,
    resource_type VARCHAR(80),
    resource_id UUID,
    detail_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_aic_audit_created ON aic_audit_log(created_at DESC);

CREATE TABLE IF NOT EXISTS aic_wallet_config (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    wallet_address VARCHAR(80) NOT NULL,
    chain_id BIGINT NOT NULL,
    network_name VARCHAR(100) NOT NULL,
    native_symbol VARCHAR(12) NOT NULL,
    last_scanned_block BIGINT,
    last_balance VARCHAR(120),
    last_checked_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS aic_blockchain_transactions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    chain_id BIGINT NOT NULL,
    tx_hash VARCHAR(80) NOT NULL,
    log_index INTEGER NOT NULL DEFAULT 0,
    from_address VARCHAR(80),
    to_address VARCHAR(80),
    asset_symbol VARCHAR(20) NOT NULL,
    amount NUMERIC(38,18) NOT NULL,
    block_number BIGINT NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'DETECTED',
    detected_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE(chain_id, tx_hash, log_index)
);
CREATE INDEX IF NOT EXISTS idx_aic_chain_tx_block ON aic_blockchain_transactions(chain_id, block_number DESC);
