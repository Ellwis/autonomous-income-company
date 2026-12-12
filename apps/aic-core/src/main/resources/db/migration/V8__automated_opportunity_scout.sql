ALTER TABLE aic_opportunities
    ADD COLUMN IF NOT EXISTS source_key VARCHAR(255),
    ADD COLUMN IF NOT EXISTS source_published_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS discovery_summary TEXT,
    ADD COLUMN IF NOT EXISTS discovery_metadata JSONB,
    ADD COLUMN IF NOT EXISTS source_company VARCHAR(200),
    ADD COLUMN IF NOT EXISTS source_location VARCHAR(300),
    ADD COLUMN IF NOT EXISTS source_employment_type VARCHAR(100),
    ADD COLUMN IF NOT EXISTS source_salary VARCHAR(180),
    ADD COLUMN IF NOT EXISTS source_is_remote BOOLEAN;

CREATE UNIQUE INDEX IF NOT EXISTS uq_aic_opportunities_source_key
    ON aic_opportunities(source_key)
    WHERE source_key IS NOT NULL;

CREATE TABLE IF NOT EXISTS aic_scout_runs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    status VARCHAR(24) NOT NULL DEFAULT 'RUNNING',
    triggered_by VARCHAR(255) NOT NULL,
    mode VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    sources_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    error_summary TEXT,
    candidates_seen INTEGER NOT NULL DEFAULT 0,
    candidates_new INTEGER NOT NULL DEFAULT 0,
    candidates_duplicate INTEGER NOT NULL DEFAULT 0,
    candidates_rejected INTEGER NOT NULL DEFAULT 0,
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_aic_scout_runs_started
    ON aic_scout_runs(started_at DESC);

CREATE UNIQUE INDEX IF NOT EXISTS uq_aic_scout_single_running
    ON aic_scout_runs((status))
    WHERE status = 'RUNNING';
