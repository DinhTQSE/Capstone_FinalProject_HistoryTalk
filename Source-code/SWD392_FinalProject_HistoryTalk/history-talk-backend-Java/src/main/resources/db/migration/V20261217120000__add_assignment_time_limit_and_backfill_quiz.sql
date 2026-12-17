-- =========================================================================
-- Flyway Migration: Add time_limit_seconds snapshot/override to assignment
-- and backfill legacy NULL time_limit_seconds on quiz / QUIZ_TEST assignment
-- =========================================================================

ALTER TABLE historical_schema.assignment
    ADD COLUMN IF NOT EXISTS time_limit_seconds INTEGER NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'chk_assignment_time_limit_seconds'
    ) THEN
        ALTER TABLE historical_schema.assignment
            ADD CONSTRAINT chk_assignment_time_limit_seconds
            CHECK (time_limit_seconds IS NULL OR (time_limit_seconds >= 60 AND time_limit_seconds <= 10800));
    END IF;
END $$;

-- Temporary data fix for legacy quizzes missing time_limit_seconds -> default 900s (15 min)
UPDATE historical_schema.quiz
SET time_limit_seconds = 900
WHERE time_limit_seconds IS NULL;

-- Backfill existing QUIZ_TEST assignments from quiz.time_limit_seconds (fallback 900s)
UPDATE historical_schema.assignment a
SET time_limit_seconds = COALESCE(
    (SELECT q.time_limit_seconds
     FROM historical_schema.quiz q
     WHERE q.quiz_id = a.target_id),
    900
)
WHERE a.assignment_type = 'QUIZ_TEST'
  AND a.time_limit_seconds IS NULL;
