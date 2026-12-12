ALTER TABLE aic_agents
    ADD COLUMN IF NOT EXISTS agent_version INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS workflow_key VARCHAR(100),
    ADD COLUMN IF NOT EXISTS status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    ADD COLUMN IF NOT EXISTS config_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN IF NOT EXISTS input_schema_json JSONB NOT NULL DEFAULT '{"type":"object"}'::jsonb,
    ADD COLUMN IF NOT EXISTS output_schema_json JSONB NOT NULL DEFAULT '{"type":"object"}'::jsonb,
    ADD COLUMN IF NOT EXISTS tool_allowlist_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS permission_profile_json JSONB NOT NULL DEFAULT '{"grants":[],"riskCeiling":"LOW"}'::jsonb,
    ADD COLUMN IF NOT EXISTS timeout_seconds INTEGER NOT NULL DEFAULT 120,
    ADD COLUMN IF NOT EXISTS max_concurrent_executions INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS max_tokens_per_execution INTEGER NOT NULL DEFAULT 4000,
    ADD COLUMN IF NOT EXISTS model_tier VARCHAR(24) NOT NULL DEFAULT 'STANDARD';

UPDATE aic_agents
SET workflow_key = COALESCE(workflow_key, agent_key),
    status = CASE WHEN enabled THEN 'ACTIVE' ELSE 'DISABLED' END
WHERE workflow_key IS NULL;

ALTER TABLE aic_agents
    ADD CONSTRAINT chk_aic_agent_status CHECK (status IN ('ACTIVE', 'PAUSED', 'DISABLED')),
    ADD CONSTRAINT chk_aic_agent_timeout CHECK (timeout_seconds BETWEEN 1 AND 86400),
    ADD CONSTRAINT chk_aic_agent_concurrency CHECK (max_concurrent_executions BETWEEN 1 AND 100),
    ADD CONSTRAINT chk_aic_agent_tokens CHECK (max_tokens_per_execution BETWEEN 1 AND 100000);

CREATE INDEX IF NOT EXISTS idx_aic_agents_status_department
    ON aic_agents(status, department);

CREATE TABLE IF NOT EXISTS aic_agent_workflows (
    workflow_key VARCHAR(100) PRIMARY KEY,
    handler_service VARCHAR(80) NOT NULL,
    schema_version VARCHAR(20) NOT NULL DEFAULT '1.0',
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    description TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_aic_agent_workflow_status CHECK (status IN ('ACTIVE', 'DISABLED'))
);

CREATE TABLE IF NOT EXISTS aic_tools (
    tool_key VARCHAR(120) PRIMARY KEY,
    name VARCHAR(160) NOT NULL,
    description TEXT NOT NULL,
    input_schema_json JSONB NOT NULL DEFAULT '{"type":"object"}'::jsonb,
    output_schema_json JSONB NOT NULL DEFAULT '{"type":"object"}'::jsonb,
    required_permissions_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    timeout_seconds INTEGER NOT NULL DEFAULT 10,
    risk_level VARCHAR(16) NOT NULL DEFAULT 'LOW',
    availability_status VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE',
    executor_key VARCHAR(120) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_aic_tool_timeout CHECK (timeout_seconds BETWEEN 1 AND 300),
    CONSTRAINT chk_aic_tool_risk CHECK (risk_level IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT chk_aic_tool_availability CHECK (availability_status IN ('AVAILABLE', 'DISABLED', 'PLANNED'))
);

INSERT INTO aic_tools(tool_key,name,description,input_schema_json,output_schema_json,required_permissions_json,timeout_seconds,risk_level,availability_status,executor_key) VALUES
('memory.search','Search Agent Memory','Search memory owned by the invoking agent or explicitly shared memory.','{"type":"object","required":["query"],"properties":{"query":{"type":"string","minLength":1,"maxLength":500},"memoryType":{"type":"string"}}}'::jsonb,'{"type":"object","required":["items"],"properties":{"items":{"type":"array"}}}'::jsonb,'["MEMORY_READ"]'::jsonb,5,'LOW','AVAILABLE','MEMORY_SEARCH'),
('memory.store','Store Agent Memory','Persist a scoped memory record for the invoking agent.','{"type":"object","required":["memoryType","summary","content"],"properties":{"memoryType":{"type":"string"},"summary":{"type":"string","maxLength":1000},"content":{"type":"object"},"expiresAt":{"type":"string","format":"date-time"}}}'::jsonb,'{"type":"object","required":["memoryId"],"properties":{"memoryId":{"type":"string","format":"uuid"}}}'::jsonb,'["MEMORY_WRITE"]'::jsonb,5,'LOW','AVAILABLE','MEMORY_STORE'),
('opportunity.read','Read Opportunity','Read a single opportunity record by ID.','{"type":"object","required":["opportunityId"],"properties":{"opportunityId":{"type":"string","format":"uuid"}}}'::jsonb,'{"type":"object"}'::jsonb,'["OPPORTUNITY_READ"]'::jsonb,5,'LOW','AVAILABLE','OPPORTUNITY_READ'),
('finance.summary.read','Read Finance Summary','Read aggregate recorded income and expense totals; never initiates payments.','{"type":"object","properties":{"currency":{"type":"string","maxLength":8}}}'::jsonb,'{"type":"object"}'::jsonb,'["FINANCE_READ"]'::jsonb,5,'MEDIUM','PLANNED','FINANCE_SUMMARY_READ'),
('task.create','Create Agent Task','Create a bounded internal task for another enabled agent.','{"type":"object","required":["agentKey","taskType","input"],"properties":{"agentKey":{"type":"string"},"taskType":{"type":"string"},"input":{"type":"object"}}}'::jsonb,'{"type":"object"}'::jsonb,'["TASK_CREATE"]'::jsonb,10,'MEDIUM','PLANNED','TASK_CREATE')
ON CONFLICT (tool_key) DO NOTHING;

CREATE TABLE IF NOT EXISTS aic_agent_memories (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_key VARCHAR(80) NOT NULL REFERENCES aic_agents(agent_key),
    memory_type VARCHAR(40) NOT NULL,
    namespace VARCHAR(120) NOT NULL DEFAULT 'default',
    visibility VARCHAR(20) NOT NULL DEFAULT 'PRIVATE',
    summary TEXT NOT NULL,
    content_json JSONB NOT NULL,
    tags_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    search_vector TSVECTOR GENERATED ALWAYS AS (
        to_tsvector('simple', coalesce(summary, '') || ' ' || coalesce(content_json::text, ''))
    ) STORED,
    created_by VARCHAR(320) NOT NULL DEFAULT 'system',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ,
    CONSTRAINT chk_aic_memory_type CHECK (memory_type IN (
        'SHORT_TERM', 'LONG_TERM', 'OPPORTUNITY_RESEARCH',
        'STRATEGY_PERFORMANCE', 'EXECUTION_HISTORY', 'AGENT_SPECIFIC'
    )),
    CONSTRAINT chk_aic_memory_visibility CHECK (visibility IN ('PRIVATE', 'SHARED'))
);

CREATE INDEX IF NOT EXISTS idx_aic_agent_memory_owner_created
    ON aic_agent_memories(agent_key, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_aic_agent_memory_expiry
    ON aic_agent_memories(expires_at) WHERE expires_at IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_aic_agent_memory_search
    ON aic_agent_memories USING GIN(search_vector);

CREATE TABLE IF NOT EXISTS aic_agent_messages (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    schema_version VARCHAR(20) NOT NULL DEFAULT '1.0',
    correlation_id UUID NOT NULL,
    sender_type VARCHAR(20) NOT NULL DEFAULT 'SYSTEM',
    sender_key VARCHAR(120),
    recipient_agent_key VARCHAR(80) NOT NULL REFERENCES aic_agents(agent_key),
    payload_json JSONB NOT NULL,
    idempotency_key VARCHAR(200) NOT NULL UNIQUE,
    task_id UUID REFERENCES aic_agent_tasks(id),
    status VARCHAR(24) NOT NULL DEFAULT 'QUEUED',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at TIMESTAMPTZ,
    error_message VARCHAR(1000),
    CONSTRAINT chk_aic_agent_message_status CHECK (status IN ('QUEUED', 'PROCESSING', 'SUCCEEDED', 'FAILED', 'CANCELLED'))
);

CREATE INDEX IF NOT EXISTS idx_aic_agent_messages_recipient_status
    ON aic_agent_messages(recipient_agent_key, status, created_at);
CREATE INDEX IF NOT EXISTS idx_aic_agent_messages_correlation
    ON aic_agent_messages(correlation_id);

INSERT INTO aic_agents(agent_key,name,department,role_description,enabled,mode,workflow_key,status,
    config_json,input_schema_json,output_schema_json,tool_allowlist_json,permission_profile_json,
    timeout_seconds,max_concurrent_executions,max_tokens_per_execution,model_tier)
VALUES
('CEO_AGENT','CEO Agent','MANAGEMENT','Coordinates goals and delegates bounded work; cannot grant permissions or budgets.',TRUE,'DEMO','CEO_PLANNING','ACTIVE',
 '{"workflow":"CEO_PLANNING","autonomy":"ADVISORY"}'::jsonb,
 '{"type":"object","required":["goal"],"properties":{"goal":{"type":"string","minLength":5,"maxLength":4000}}}'::jsonb,
 '{"type":"object","required":["plan","nextActions"],"properties":{"plan":{"type":"string"},"nextActions":{"type":"array"}}}'::jsonb,
 '["memory.search","memory.store","task.create"]'::jsonb,
 '{"grants":["MEMORY_READ","MEMORY_WRITE","MEMORY_READ_SHARED","TASK_CREATE"],"riskCeiling":"MEDIUM"}'::jsonb,120,1,6000,'STANDARD'),
('OPPORTUNITY_SCOUT_AGENT','Opportunity Scout Agent','DISCOVERY','Discovers candidates from approved sources and records provenance.',TRUE,'DEMO','OPPORTUNITY_DISCOVERY','ACTIVE',
 '{"workflow":"OPPORTUNITY_DISCOVERY","autonomy":"READ_ONLY"}'::jsonb,
 '{"type":"object","properties":{"countryCode":{"type":"string"},"profileSkills":{"type":"array","items":{"type":"string"}}}}'::jsonb,
 '{"type":"object","required":["candidates"],"properties":{"candidates":{"type":"array"}}}'::jsonb,
 '["opportunity.read","memory.search","memory.store"]'::jsonb,
 '{"grants":["OPPORTUNITY_READ","MEMORY_READ","MEMORY_WRITE"],"riskCeiling":"LOW"}'::jsonb,180,2,5000,'STANDARD'),
('RESEARCH_AGENT','Research Agent','RESEARCH','Builds evidence-backed research summaries with source provenance.',TRUE,'DEMO','RESEARCH_SYNTHESIS','ACTIVE',
 '{"workflow":"RESEARCH_SYNTHESIS","autonomy":"READ_ONLY"}'::jsonb,
 '{"type":"object","required":["subject"],"properties":{"subject":{"type":"string"},"sources":{"type":"array"}}}'::jsonb,
 '{"type":"object","required":["findings","evidenceGaps"],"properties":{"findings":{"type":"array"},"evidenceGaps":{"type":"array"}}}'::jsonb,
 '["opportunity.read","memory.search","memory.store"]'::jsonb,
 '{"grants":["OPPORTUNITY_READ","MEMORY_READ","MEMORY_WRITE"],"riskCeiling":"LOW"}'::jsonb,180,2,6000,'STANDARD'),
('VERIFICATION_AGENT','Verification Agent','VERIFICATION','Checks independent evidence, eligibility, payout proof and risk gates.',TRUE,'DEMO','EVIDENCE_VERIFICATION','ACTIVE',
 '{"workflow":"EVIDENCE_VERIFICATION","autonomy":"READ_ONLY"}'::jsonb,
 '{"type":"object","required":["evidence"],"properties":{"evidence":{"type":"object"}}}'::jsonb,
 '{"type":"object","required":["decision","checks"],"properties":{"decision":{"type":"string"},"checks":{"type":"array"}}}'::jsonb,
 '["opportunity.read","memory.search","memory.store"]'::jsonb,
 '{"grants":["OPPORTUNITY_READ","MEMORY_READ","MEMORY_WRITE"],"riskCeiling":"LOW"}'::jsonb,120,1,4000,'STANDARD'),
('STRATEGY_AGENT','Strategy Agent','STRATEGY','Ranks legal opportunities using expected value, risk, time and capital constraints.',TRUE,'DEMO','STRATEGY_SCORING','ACTIVE',
 '{"workflow":"STRATEGY_SCORING","autonomy":"ADVISORY"}'::jsonb,
 '{"type":"object","required":["candidates"],"properties":{"candidates":{"type":"array"},"constraints":{"type":"object"}}}'::jsonb,
 '{"type":"object","required":["rankedCandidates"],"properties":{"rankedCandidates":{"type":"array"}}}'::jsonb,
 '["opportunity.read","memory.search","memory.store"]'::jsonb,
 '{"grants":["OPPORTUNITY_READ","MEMORY_READ","MEMORY_WRITE"],"riskCeiling":"LOW"}'::jsonb,120,1,4000,'STANDARD'),
('EXECUTION_AGENT','Execution Agent','EXECUTION','Approval-gated execution adapter; external actions are disabled in Phase 1.',FALSE,'DEMO','APPROVAL_GATED_EXECUTION','DISABLED',
 '{"workflow":"APPROVAL_GATED_EXECUTION","autonomy":"DISABLED"}'::jsonb,
 '{"type":"object","required":["approvedAction"],"properties":{"approvedAction":{"type":"object"}}}'::jsonb,
 '{"type":"object","required":["status"],"properties":{"status":{"type":"string"}}}'::jsonb,
 '[]'::jsonb,'{"grants":[],"riskCeiling":"LOW"}'::jsonb,60,1,2000,'STANDARD'),
('SOFTWARE_ENGINEER_AGENT','Software Engineer Agent','ENGINEERING','Produces reviewed implementation plans and tests; no production deployment.',TRUE,'DEMO','ENGINEERING_PLAN','ACTIVE',
 '{"workflow":"ENGINEERING_PLAN","autonomy":"PLAN_ONLY"}'::jsonb,
 '{"type":"object","required":["issue"],"properties":{"issue":{"type":"object"}}}'::jsonb,
 '{"type":"object","required":["changePlan","testPlan","risks"],"properties":{"changePlan":{"type":"string"},"testPlan":{"type":"array"},"risks":{"type":"array"}}}'::jsonb,
 '["memory.search","memory.store"]'::jsonb,
 '{"grants":["MEMORY_READ","MEMORY_WRITE"],"riskCeiling":"LOW"}'::jsonb,180,1,6000,'STANDARD'),
('MARKETING_AGENT','Marketing Agent','MARKETING','Creates compliant marketing briefs and draft copy; never publishes automatically.',TRUE,'DEMO','MARKETING_DRAFT','ACTIVE',
 '{"workflow":"MARKETING_DRAFT","autonomy":"DRAFT_ONLY"}'::jsonb,
 '{"type":"object","required":["product","audience"],"properties":{"product":{"type":"string"},"audience":{"type":"string"},"constraints":{"type":"array"}}}'::jsonb,
 '{"type":"object","required":["brief","drafts"],"properties":{"brief":{"type":"string"},"drafts":{"type":"array"}}}'::jsonb,
 '["memory.search","memory.store"]'::jsonb,
 '{"grants":["MEMORY_READ","MEMORY_WRITE"],"riskCeiling":"LOW"}'::jsonb,120,1,5000,'STANDARD'),
('FINANCE_AGENT','Finance Agent','FINANCE','Analyzes recorded income, expenses and realized profit; cannot move funds.',TRUE,'DEMO','FINANCE_ANALYSIS','ACTIVE',
 '{"workflow":"FINANCE_ANALYSIS","autonomy":"READ_ONLY"}'::jsonb,
 '{"type":"object","properties":{"currency":{"type":"string"},"records":{"type":"array"}}}'::jsonb,
 '{"type":"object","required":["summary","warnings"],"properties":{"summary":{"type":"object"},"warnings":{"type":"array"}}}'::jsonb,
 '["memory.search","memory.store","finance.summary.read"]'::jsonb,
 '{"grants":["MEMORY_READ","MEMORY_WRITE","FINANCE_READ"],"riskCeiling":"MEDIUM"}'::jsonb,60,1,3000,'STANDARD'),
('LEARNING_AGENT','Learning Agent','LEARNING','Extracts reusable lessons from outcomes and stores scoped knowledge.',TRUE,'DEMO','OUTCOME_LEARNING','ACTIVE',
 '{"workflow":"OUTCOME_LEARNING","autonomy":"ADVISORY"}'::jsonb,
 '{"type":"object","required":["outcome"],"properties":{"outcome":{"type":"object"}}}'::jsonb,
 '{"type":"object","required":["lessons","memoryCandidates"],"properties":{"lessons":{"type":"array"},"memoryCandidates":{"type":"array"}}}'::jsonb,
 '["memory.search","memory.store"]'::jsonb,
 '{"grants":["MEMORY_READ","MEMORY_WRITE","MEMORY_READ_SHARED"],"riskCeiling":"LOW"}'::jsonb,120,1,4000,'STANDARD'),
('SECURITY_AGENT','Security Agent','SECURITY','Reviews risk, permissions and security evidence; cannot grant itself access.',TRUE,'DEMO','SECURITY_REVIEW','ACTIVE',
 '{"workflow":"SECURITY_REVIEW","autonomy":"REVIEW_ONLY"}'::jsonb,
 '{"type":"object","required":["subject"],"properties":{"subject":{"type":"string"},"context":{"type":"object"}}}'::jsonb,
 '{"type":"object","required":["riskLevel","findings"],"properties":{"riskLevel":{"type":"string"},"findings":{"type":"array"}}}'::jsonb,
 '["memory.search","memory.store"]'::jsonb,
 '{"grants":["MEMORY_READ","MEMORY_WRITE"],"riskCeiling":"LOW"}'::jsonb,120,1,4000,'STANDARD')
ON CONFLICT (agent_key) DO UPDATE SET
    workflow_key = EXCLUDED.workflow_key,
    status = EXCLUDED.status,
    config_json = EXCLUDED.config_json,
    input_schema_json = EXCLUDED.input_schema_json,
    output_schema_json = EXCLUDED.output_schema_json,
    tool_allowlist_json = EXCLUDED.tool_allowlist_json,
    permission_profile_json = EXCLUDED.permission_profile_json,
    timeout_seconds = EXCLUDED.timeout_seconds,
    max_concurrent_executions = EXCLUDED.max_concurrent_executions,
    max_tokens_per_execution = EXCLUDED.max_tokens_per_execution,
    model_tier = EXCLUDED.model_tier;

UPDATE aic_agents SET enabled = FALSE WHERE agent_key = 'EXECUTION_AGENT';

INSERT INTO aic_agent_workflows(workflow_key,handler_service,schema_version,status,description) VALUES
('CEO_PLANNING','PYTHON_AGENT_RUNTIME','1.0','ACTIVE','Goal decomposition and bounded delegation plan'),
('OPPORTUNITY_DISCOVERY','PYTHON_AGENT_RUNTIME','1.0','ACTIVE','Approved-source opportunity discovery plan'),
('RESEARCH_SYNTHESIS','PYTHON_AGENT_RUNTIME','1.0','ACTIVE','Evidence-backed research synthesis'),
('EVIDENCE_VERIFICATION','PYTHON_AGENT_RUNTIME','1.0','ACTIVE','Independent evidence and eligibility gate checks'),
('STRATEGY_SCORING','PYTHON_AGENT_RUNTIME','1.0','ACTIVE','Risk-adjusted opportunity scoring'),
('APPROVAL_GATED_EXECUTION','PYTHON_AGENT_RUNTIME','1.0','DISABLED','Execution adapter disabled in Phase 1'),
('ENGINEERING_PLAN','PYTHON_AGENT_RUNTIME','1.0','ACTIVE','Code change and test planning only'),
('MARKETING_DRAFT','PYTHON_AGENT_RUNTIME','1.0','ACTIVE','Compliant marketing draft generation'),
('FINANCE_ANALYSIS','PYTHON_AGENT_RUNTIME','1.0','ACTIVE','Read-only recorded income and expense analysis'),
('OUTCOME_LEARNING','PYTHON_AGENT_RUNTIME','1.0','ACTIVE','Outcome lesson extraction; no automatic shared write'),
('SECURITY_REVIEW','PYTHON_AGENT_RUNTIME','1.0','ACTIVE','Permission and risk review')
ON CONFLICT (workflow_key) DO NOTHING;
