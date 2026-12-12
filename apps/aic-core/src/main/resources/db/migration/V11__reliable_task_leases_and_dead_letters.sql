ALTER TABLE aic_agent_tasks
    ADD COLUMN IF NOT EXISTS priority INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS claimed_by VARCHAR(120),
    ADD COLUMN IF NOT EXISTS lease_expires_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS execution_deadline_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS last_heartbeat_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS timeout_seconds INTEGER NOT NULL DEFAULT 300,
    ADD COLUMN IF NOT EXISTS failure_classification VARCHAR(80),
    ADD COLUMN IF NOT EXISTS cancelled_at TIMESTAMPTZ;

ALTER TABLE aic_agent_tasks
    ADD CONSTRAINT chk_aic_task_timeout_seconds CHECK (timeout_seconds BETWEEN 1 AND 86400);

CREATE INDEX IF NOT EXISTS idx_aic_tasks_claimable
    ON aic_agent_tasks(priority DESC, available_at, created_at)
    WHERE status = 'QUEUED';

CREATE INDEX IF NOT EXISTS idx_aic_tasks_expired_lease
    ON aic_agent_tasks(lease_expires_at)
    WHERE status = 'RUNNING';

CREATE TABLE IF NOT EXISTS aic_task_attempts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    task_id UUID NOT NULL REFERENCES aic_agent_tasks(id) ON DELETE CASCADE,
    attempt_number INTEGER NOT NULL,
    worker_id VARCHAR(120) NOT NULL,
    status VARCHAR(24) NOT NULL,
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_heartbeat_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    lease_expires_at TIMESTAMPTZ NOT NULL,
    finished_at TIMESTAMPTZ,
    failure_classification VARCHAR(80),
    error_message VARCHAR(1000),
    UNIQUE(task_id, attempt_number),
    CONSTRAINT chk_aic_task_attempt_status
        CHECK (status IN ('RUNNING', 'SUCCEEDED', 'FAILED', 'EXPIRED', 'CANCELLED'))
);

CREATE INDEX IF NOT EXISTS idx_aic_task_attempts_task_started
    ON aic_task_attempts(task_id, started_at DESC);

-- Give pre-migration RUNNING tasks an immediately recoverable lease and an audit attempt.
UPDATE aic_agent_tasks
SET claimed_by = 'legacy-worker',
    attempt_count = GREATEST(attempt_count, 1),
    lease_expires_at = now(),
    execution_deadline_at = now(),
    last_heartbeat_at = now()
WHERE status = 'RUNNING' AND lease_expires_at IS NULL;

INSERT INTO aic_task_attempts(task_id, attempt_number, worker_id, status, lease_expires_at, finished_at,
    failure_classification, error_message)
SELECT t.id, GREATEST(t.attempt_count, 1), 'legacy-worker', 'RUNNING', now(), NULL, NULL, NULL
FROM aic_agent_tasks t
WHERE t.status = 'RUNNING'
  AND NOT EXISTS (SELECT 1 FROM aic_task_attempts a WHERE a.task_id = t.id);

CREATE TABLE IF NOT EXISTS aic_task_dead_letters (
    task_id UUID PRIMARY KEY REFERENCES aic_agent_tasks(id) ON DELETE CASCADE,
    failure_classification VARCHAR(80) NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    attempts_exhausted INTEGER NOT NULL,
    payload_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    failed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolved_at TIMESTAMPTZ,
    resolution_note TEXT
);

CREATE INDEX IF NOT EXISTS idx_aic_task_dead_letters_failed_at
    ON aic_task_dead_letters(failed_at DESC);
