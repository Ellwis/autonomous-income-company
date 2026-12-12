CREATE TABLE aic_schema_metadata (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    schema_version VARCHAR(32) NOT NULL,
    installed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO aic_schema_metadata (id, schema_version)
VALUES (1, 'foundation-1');

CREATE TABLE system_settings (
    setting_key VARCHAR(120) PRIMARY KEY,
    setting_value JSONB NOT NULL,
    is_sensitive BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_system_settings_updated_at ON system_settings (updated_at);
