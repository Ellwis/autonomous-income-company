CREATE TABLE aic_llm_usage (
    id UUID PRIMARY KEY,
    task_id UUID NOT NULL,
    model VARCHAR(200) NOT NULL,
    reserved_input_tokens INTEGER NOT NULL CHECK (reserved_input_tokens > 0),
    reserved_output_tokens INTEGER NOT NULL CHECK (reserved_output_tokens > 0),
    input_price_per_million NUMERIC(18,9) NOT NULL CHECK (input_price_per_million >= 0),
    output_price_per_million NUMERIC(18,9) NOT NULL CHECK (output_price_per_million >= 0),
    reserved_usd NUMERIC(24,12) NOT NULL CHECK (reserved_usd >= 0),
    input_tokens INTEGER CHECK (input_tokens >= 0),
    output_tokens INTEGER CHECK (output_tokens >= 0),
    actual_usd NUMERIC(24,12) CHECK (actual_usd >= 0),
    status VARCHAR(24) NOT NULL DEFAULT 'RESERVED' CHECK (status IN ('RESERVED','CONFIRMED','UNKNOWN')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    settled_at TIMESTAMPTZ
);
CREATE INDEX idx_aic_llm_usage_day ON aic_llm_usage(created_at);
CREATE INDEX idx_aic_llm_usage_task ON aic_llm_usage(task_id);

ALTER TABLE aic_blockchain_transactions ADD COLUMN attribution_status VARCHAR(24) NOT NULL DEFAULT 'UNATTRIBUTED'
    CHECK (attribution_status IN ('UNATTRIBUTED','MATCHED','LEGACY_UNVERIFIED'));
UPDATE aic_blockchain_transactions SET attribution_status='LEGACY_UNVERIFIED' WHERE status='INCOME_RECORDED';
