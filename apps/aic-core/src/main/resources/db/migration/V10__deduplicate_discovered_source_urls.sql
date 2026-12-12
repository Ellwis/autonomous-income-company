CREATE UNIQUE INDEX IF NOT EXISTS uq_aic_opportunities_discovered_url
    ON aic_opportunities(source_url)
    WHERE source_key IS NOT NULL AND source_url IS NOT NULL;
