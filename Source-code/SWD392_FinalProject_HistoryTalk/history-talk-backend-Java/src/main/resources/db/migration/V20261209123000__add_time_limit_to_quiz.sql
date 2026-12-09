-- =========================================================================
-- Flyway Migration: Add optional time limit (seconds) to quiz table
-- =========================================================================

ALTER TABLE historical_schema.quiz
    ADD COLUMN IF NOT EXISTS time_limit_seconds INT NULL;
