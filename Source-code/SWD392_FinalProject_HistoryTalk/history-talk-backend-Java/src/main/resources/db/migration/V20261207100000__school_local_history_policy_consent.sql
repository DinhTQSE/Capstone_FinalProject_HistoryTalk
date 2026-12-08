-- =========================================================================
-- Flyway Migration: the School Admin now accepts the local-history content
-- policy on first sign-in (no longer ticked by the System Admin when the
-- school is created). Record when and by whom it was accepted.
-- =========================================================================

ALTER TABLE historical_schema.school
    ADD COLUMN IF NOT EXISTS local_history_policy_accepted_at TIMESTAMP NULL,
    ADD COLUMN IF NOT EXISTS local_history_policy_accepted_by UUID NULL;
