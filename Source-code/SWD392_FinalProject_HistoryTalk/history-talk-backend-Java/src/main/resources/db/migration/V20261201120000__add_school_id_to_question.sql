-- =========================================================================
-- Flyway V20261201120000: Add school_id to question table for SaaS tenant isolation
-- Global question bank rows keep school_id = NULL; school-authored quiz questions
-- belong to their school so they never leak into the global Content Admin bank
-- and teachers cannot overwrite global or other schools' questions.
-- =========================================================================

ALTER TABLE historical_schema.question
    ADD COLUMN IF NOT EXISTS school_id UUID NULL
        REFERENCES historical_schema.school(id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_question_school_id
    ON historical_schema.question(school_id);

-- Backfill existing questions that are linked exclusively to quizzes of a single school
-- (never linked to any global quiz with school_id IS NULL).
UPDATE historical_schema.question q
SET school_id = sub.only_school_id
FROM (
    SELECT qq.question_id,
           MIN(hc.school_id::text)::uuid AS only_school_id
    FROM historical_schema.quiz_question qq
    JOIN historical_schema.quiz z ON z.quiz_id = qq.quiz_id
    JOIN historical_schema.historical_context hc ON hc.context_id = z.context_id
    GROUP BY qq.question_id
    HAVING COUNT(DISTINCT hc.school_id) = 1
       AND COUNT(*) FILTER (WHERE hc.school_id IS NULL) = 0
) sub
WHERE q.question_id = sub.question_id
  AND q.school_id IS NULL;
