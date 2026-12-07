-- =========================================================================
-- Flyway Migration: Extend Assignments for Battle Map Memory, Visual Novel
-- Reading, and 2-Step AI Chat + Oral Exam Workflow (Sprint 11)
-- =========================================================================

-- 1. Extend assignment table with oral-exam question count for AI_CHAT_ROLEPLAY (Step 2)
ALTER TABLE historical_schema.assignment
    ADD COLUMN IF NOT EXISTS exam_question_count INT NULL;

-- 2. Extend assignment_submission table with Step-2 Exam, Battle Map Memory, and Visual Novel metrics
ALTER TABLE historical_schema.assignment_submission
    ADD COLUMN IF NOT EXISTS exam_session_id          UUID NULL REFERENCES historical_schema.chat_session(session_id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS exam_score               NUMERIC(4, 2) NULL,
    ADD COLUMN IF NOT EXISTS exam_correct_count       INT NULL,
    ADD COLUMN IF NOT EXISTS exam_partial_count       INT NULL,
    ADD COLUMN IF NOT EXISTS exam_incorrect_count     INT NULL,
    ADD COLUMN IF NOT EXISTS exam_total_questions     INT NULL,
    ADD COLUMN IF NOT EXISTS map_accuracy_percent     NUMERIC(5, 2) NULL,
    ADD COLUMN IF NOT EXISTS map_attempt_json         JSONB NULL,
    ADD COLUMN IF NOT EXISTS map_result_json          JSONB NULL,
    ADD COLUMN IF NOT EXISTS vn_completed_nodes_count INT NULL,
    ADD COLUMN IF NOT EXISTS vn_quiz_correct_count    INT NULL,
    ADD COLUMN IF NOT EXISTS vn_quiz_total_count      INT NULL,
    ADD COLUMN IF NOT EXISTS vn_end_node_id           VARCHAR(100) NULL;

CREATE INDEX IF NOT EXISTS idx_submission_exam_session_id
    ON historical_schema.assignment_submission(exam_session_id);
