-- =========================================================================
-- Flyway Migration: Add quiz time limit (seconds) to assignment table
-- =========================================================================

ALTER TABLE historical_schema.assignment
    ADD COLUMN IF NOT EXISTS time_limit_seconds INT NULL;
