ALTER TABLE aic_execution_plans DROP CONSTRAINT chk_aic_execution_status;
ALTER TABLE aic_execution_plans ADD CONSTRAINT chk_aic_execution_status
    CHECK (status IN ('PLANNED','APPROVAL_PENDING','APPROVED','DRY_RUN_COMPLETED','ARTIFACT_COMPLETED',
                      'SUBMITTED','CONFIRMED','REVERTED','FAILED','BLOCKED'));
