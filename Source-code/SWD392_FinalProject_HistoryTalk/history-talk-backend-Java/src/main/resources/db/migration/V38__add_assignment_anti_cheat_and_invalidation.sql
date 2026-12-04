-- =========================================================================
-- Flyway V38: Assignment Anti-Cheat Logs, Reading Heartbeat & Invalidation
-- =========================================================================

-- 1. Extend assignment_submission with anti-cheat summary, reading heartbeat & invalidation audit columns
ALTER TABLE historical_schema.assignment_submission
    ADD COLUMN IF NOT EXISTS tab_switch_count          INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS total_away_seconds        INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS last_reading_heartbeat_at TIMESTAMP WITH TIME ZONE NULL,
    ADD COLUMN IF NOT EXISTS original_score            NUMERIC(4, 2) NULL,
    ADD COLUMN IF NOT EXISTS previous_status           VARCHAR(20) NULL,
    ADD COLUMN IF NOT EXISTS invalidated_at            TIMESTAMP WITH TIME ZONE NULL,
    ADD COLUMN IF NOT EXISTS invalidated_by            UUID NULL REFERENCES historical_schema."user"(uid) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS invalidation_reason       TEXT NULL;

CREATE INDEX IF NOT EXISTS idx_submission_tab_switch_count
    ON historical_schema.assignment_submission(assignment_id, tab_switch_count);

-- 2. Detailed anti-cheat event log table (one row per away event > 2 seconds)
CREATE TABLE IF NOT EXISTS historical_schema.assignment_anti_cheat_log (
    id                    UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    submission_id         UUID NOT NULL REFERENCES historical_schema.assignment_submission(id) ON DELETE CASCADE,
    event_type            VARCHAR(30) NOT NULL DEFAULT 'TAB_SWITCH', -- 'TAB_SWITCH', 'WINDOW_BLUR', 'PAGE_LEAVE'
    left_at               TIMESTAMP WITH TIME ZONE NOT NULL,
    returned_at           TIMESTAMP WITH TIME ZONE NULL,
    away_duration_seconds INT NOT NULL,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_anti_cheat_log_submission_id
    ON historical_schema.assignment_anti_cheat_log(submission_id, left_at DESC);
