UPDATE aic_opportunities
SET status='REJECTED',
    risk_score=85,
    discovery_summary='Requires an on-chain write to claim or submit. Zero-cost participation is not verified.',
    analysis_json=COALESCE(analysis_json, '{}'::jsonb) || '{"recommended":false,"riskScore":85,"capitalGate":"ONCHAIN_WRITE_REQUIRED"}'::jsonb,
    updated_at=now()
WHERE source_name='GITHUB_BOUNTIES' AND status='ANALYZED'
  AND (description ~* '(claim|submit|register)[^.\n]{0,40}on[- ]chain'
      OR description ~* 'mainnet[[:space:]]*=[[:space:]]*true');
