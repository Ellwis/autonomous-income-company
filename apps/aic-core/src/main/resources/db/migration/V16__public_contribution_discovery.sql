ALTER TABLE aic_scout_runs ADD COLUMN source_scope VARCHAR(32) NOT NULL DEFAULT 'JOB_FEEDS';

UPDATE aic_opportunity_sources
SET enabled=FALSE, updated_at=now()
WHERE source_key IN ('REMOTIVE', 'HIMALAYAS', 'REMOTEOK', 'ARBEITNOW');

INSERT INTO aic_opportunity_sources(
    source_key, display_name, connector_key, base_url, enabled, terms_review_status,
    terms_reviewed_at, terms_reviewed_by, config_json
) VALUES (
    'GITHUB_BOUNTIES', 'GitHub open-source rewards', 'GITHUB_BOUNTIES',
    'https://api.github.com/search/issues', TRUE, 'APPROVED', now(),
    'AIC_PUBLIC_API_TERMS_REVIEW',
    '{"purpose":"Private read-only discovery","paidParticipation":"UNVERIFIED","attributionRequired":true}'::jsonb
);
