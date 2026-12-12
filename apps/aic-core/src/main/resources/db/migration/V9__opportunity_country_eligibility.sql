ALTER TABLE aic_opportunities
    ADD COLUMN IF NOT EXISTS source_country_eligibility VARCHAR(20) NOT NULL DEFAULT 'UNKNOWN';

ALTER TABLE aic_opportunities
    ADD CONSTRAINT chk_aic_opportunity_country_eligibility
    CHECK (source_country_eligibility IN ('ELIGIBLE', 'INELIGIBLE', 'UNKNOWN'));
