-- =========================================================================
-- Flyway Migration: an answer may be reported again once the earlier report is closed
-- (a fix may not have worked), so only one OPEN report per user and answer is enforced.
-- =========================================================================

DROP INDEX IF EXISTS historical_schema.uq_message_report_reporter_message;

CREATE UNIQUE INDEX IF NOT EXISTS uq_message_report_reporter_message_open
    ON historical_schema.message_report (reporter_uid, message_id)
    WHERE message_id IS NOT NULL AND status IN ('PENDING_SCHOOL', 'PENDING_SYSTEM');
