-- =========================================================================
-- Flyway Migration: Reports of wrong or inappropriate AI chat answers
-- A school user's report goes to the school admin, who may escalate it to the
-- system admin; anyone else's report goes to the system admin directly.
-- The answer is copied into the report so it can still be read if the chat is deleted.
-- =========================================================================

CREATE TABLE IF NOT EXISTS historical_schema.message_report (
    id                      UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    reporter_uid            UUID         NOT NULL REFERENCES historical_schema."user"(uid) ON DELETE CASCADE,
    reporter_role           VARCHAR(30)  NOT NULL,
    school_id               UUID         REFERENCES historical_schema.school(id) ON DELETE CASCADE,
    message_id              UUID         REFERENCES historical_schema.message(message_id) ON DELETE SET NULL,
    session_id              UUID,
    character_name          VARCHAR(255),
    user_question           TEXT,
    reported_content        TEXT,
    reason                  VARCHAR(30)  NOT NULL,
    description             VARCHAR(1000),
    status                  VARCHAR(30)  NOT NULL,
    school_handled_by_uid   UUID         REFERENCES historical_schema."user"(uid) ON DELETE SET NULL,
    school_note             VARCHAR(500),
    school_handled_at       TIMESTAMP,
    escalated_at            TIMESTAMP,
    system_handled_by_uid   UUID         REFERENCES historical_schema."user"(uid) ON DELETE SET NULL,
    system_note             VARCHAR(500),
    system_handled_at       TIMESTAMP,
    created_at              TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_message_report_school_status
    ON historical_schema.message_report (school_id, status);
CREATE INDEX IF NOT EXISTS idx_message_report_status
    ON historical_schema.message_report (status);
CREATE INDEX IF NOT EXISTS idx_message_report_reporter
    ON historical_schema.message_report (reporter_uid);
CREATE UNIQUE INDEX IF NOT EXISTS uq_message_report_reporter_message
    ON historical_schema.message_report (reporter_uid, message_id)
    WHERE message_id IS NOT NULL;
