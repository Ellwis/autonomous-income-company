CREATE TABLE aic_source_admission (
    source_key VARCHAR(80) PRIMARY KEY,
    display_name VARCHAR(160) NOT NULL,
    rank INTEGER NOT NULL UNIQUE CHECK(rank>0),
    owner_country CHAR(2) NOT NULL CHECK(owner_country ~ '^[A-Z]{2}$'),
    automation VARCHAR(8) NOT NULL CHECK(automation IN ('PASS','FAIL','UNKNOWN')),
    zero_capital VARCHAR(8) NOT NULL CHECK(zero_capital IN ('PASS','FAIL','UNKNOWN')),
    lawful_payout VARCHAR(8) NOT NULL CHECK(lawful_payout IN ('PASS','FAIL','UNKNOWN')),
    payout_proof VARCHAR(8) NOT NULL CHECK(payout_proof IN ('PASS','FAIL','UNKNOWN')),
    positive_net VARCHAR(8) NOT NULL CHECK(positive_net IN ('PASS','FAIL','UNKNOWN')),
    expected_revenue_usd NUMERIC(18,8) CHECK(expected_revenue_usd>=0),
    expected_cost_usd NUMERIC(18,8) CHECK(expected_cost_usd>=0),
    evidence JSONB NOT NULL CHECK(jsonb_typeof(evidence)='object'),
    reason TEXT NOT NULL,
    reviewed_at TIMESTAMPTZ NOT NULL,
    activated BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE TABLE aic_autonomy_controls (
    id INTEGER PRIMARY KEY CHECK(id=1),
    kill_switch BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO aic_autonomy_controls(id) VALUES (1);
-- Historical records are retained unchanged; only verified matched receipts enter the new KPI.
ALTER TABLE aic_income_records ADD COLUMN matched_payment_verified_at TIMESTAMPTZ;
ALTER TABLE aic_income_records ADD COLUMN matched_received_usd NUMERIC(18,8) CHECK (matched_received_usd>=0);
ALTER TABLE aic_income_records ADD CONSTRAINT ck_aic_verified_income CHECK
    ((matched_payment_verified_at IS NULL AND matched_received_usd IS NULL)
      OR (matched_payment_verified_at IS NOT NULL AND matched_received_usd IS NOT NULL
        AND status IN ('RECEIVED','WALLET_RECEIVED') AND received_at IS NOT NULL));
