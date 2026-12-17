-- =========================================================================
-- Flyway Migration: Track server-side compare count for BATTLE_MAP_MEMORY
-- Max 3 preview comparisons, -1.00 point penalty per comparison
-- =========================================================================

ALTER TABLE historical_schema.assignment_submission
    ADD COLUMN IF NOT EXISTS map_compare_count INTEGER NOT NULL DEFAULT 0;
