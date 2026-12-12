CREATE TABLE IF NOT EXISTS aic_service_offers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    slug VARCHAR(120) NOT NULL UNIQUE,
    name VARCHAR(180) NOT NULL,
    description TEXT NOT NULL,
    price_min NUMERIC(18,2),
    price_max NUMERIC(18,2),
    currency VARCHAR(8) NOT NULL DEFAULT 'USD',
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_aic_service_offer_price_range CHECK (
        price_min IS NULL OR price_max IS NULL OR price_max >= price_min
    )
);

CREATE TABLE IF NOT EXISTS aic_leads (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    source_type VARCHAR(32) NOT NULL DEFAULT 'MANUAL',
    source_key VARCHAR(320),
    contact_basis VARCHAR(32) NOT NULL DEFAULT 'UNVERIFIED',
    contact_evidence_url TEXT,
    contact_name VARCHAR(200),
    email VARCHAR(320),
    company VARCHAR(200),
    title VARCHAR(300) NOT NULL,
    description TEXT NOT NULL,
    source_url TEXT,
    stage VARCHAR(32) NOT NULL DEFAULT 'NEW',
    fit_score INTEGER NOT NULL DEFAULT 0,
    risk_score INTEGER NOT NULL DEFAULT 0,
    country_eligibility VARCHAR(20) NOT NULL DEFAULT 'UNKNOWN',
    offer_id UUID REFERENCES aic_service_offers(id) ON DELETE SET NULL,
    draft_subject VARCHAR(300),
    draft_body TEXT,
    next_follow_up_at TIMESTAMPTZ,
    last_contact_at TIMESTAMPTZ,
    approved_at TIMESTAMPTZ,
    opt_out_at TIMESTAMPTZ,
    rejection_reason TEXT,
    metadata_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_aic_lead_source_type CHECK (source_type IN ('MANUAL','HACKER_NEWS','PORTFOLIO_INBOX','JOB_FEED')),
    CONSTRAINT chk_aic_lead_contact_basis CHECK (contact_basis IN ('PUBLISHED_FOR_CONTACT','INBOUND','UNVERIFIED')),
    CONSTRAINT chk_aic_lead_stage CHECK (stage IN ('NEW','QUALIFIED','DRAFT_READY','AWAITING_APPROVAL','APPROVED_TO_CONTACT','CONTACTED','INTERESTED','QUESTION','NEGOTIATING','WON','LOST','OPTED_OUT','CLOSED')),
    CONSTRAINT chk_aic_lead_eligibility CHECK (country_eligibility IN ('ELIGIBLE','INELIGIBLE','UNKNOWN')),
    CONSTRAINT chk_aic_lead_scores CHECK (fit_score BETWEEN 0 AND 100 AND risk_score BETWEEN 0 AND 100),
    CONSTRAINT chk_aic_lead_opt_out_permanent CHECK ((stage = 'OPTED_OUT') = (opt_out_at IS NOT NULL))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_aic_leads_source_key
    ON aic_leads(source_key) WHERE source_key IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_aic_leads_email_normalized
    ON aic_leads(LOWER(email)) WHERE email IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_aic_leads_stage_created
    ON aic_leads(stage, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_aic_leads_follow_up
    ON aic_leads(next_follow_up_at) WHERE next_follow_up_at IS NOT NULL AND stage NOT IN ('CLOSED','LOST','WON','OPTED_OUT');

CREATE TABLE IF NOT EXISTS aic_lead_activities (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    lead_id UUID REFERENCES aic_leads(id) ON DELETE CASCADE,
    actor VARCHAR(320) NOT NULL DEFAULT 'SYSTEM',
    action VARCHAR(80) NOT NULL,
    summary TEXT NOT NULL,
    details_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_aic_lead_activities_created
    ON aic_lead_activities(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_aic_lead_activities_lead
    ON aic_lead_activities(lead_id, created_at DESC);

CREATE TABLE IF NOT EXISTS aic_system_controls (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    kill_switch_active BOOLEAN NOT NULL DEFAULT FALSE,
    send_mode VARCHAR(16) NOT NULL DEFAULT 'DRY_RUN',
    daily_new_contact_limit INTEGER NOT NULL DEFAULT 5,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_aic_send_mode CHECK (send_mode IN ('DRY_RUN','LIVE')),
    CONSTRAINT chk_aic_daily_contact_limit CHECK (daily_new_contact_limit BETWEEN 1 AND 5)
);

INSERT INTO aic_system_controls(id) VALUES (1) ON CONFLICT (id) DO NOTHING;

INSERT INTO aic_service_offers(slug, name, description, currency, active)
VALUES (
    'automation-api-integration',
    'Automation & API Integration',
    'Business workflow automation, REST API integrations, webhooks and reliable system-to-system connections.',
    'USD', TRUE
)
ON CONFLICT (slug) DO NOTHING;
