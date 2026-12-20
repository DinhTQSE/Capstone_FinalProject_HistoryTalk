package com.historytalk.repository;

import com.historytalk.entity.quiz.QuizAnswerDetail;
import com.historytalk.repository.dashboard.DashboardTopWrongQuestionProjection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public interface QuizAnswerDetailRepository extends JpaRepository<QuizAnswerDetail, UUID> {

    @Query("""
            SELECT d FROM QuizAnswerDetail d
            JOIN FETCH d.question q
            WHERE d.quizSession.sessionId = :sessionId
              AND d.deletedAt IS NULL
              AND q.deletedAt IS NULL
            ORDER BY q.createdAt ASC
            """)
    List<QuizAnswerDetail> findBySessionId(@Param("sessionId") UUID sessionId);

    @Query(value = """
            SELECT CAST(qad.question_id AS text) AS "questionId",
                   question.content AS "questionContent",
                   CAST(q.quiz_id AS text) AS "quizId",
                   q.title AS "quizTitle",
                   COUNT(*) FILTER (WHERE qad.is_correct = false) AS "wrongAnswers",
                   COUNT(*) AS "totalAnswers",
                   CASE
                       WHEN COUNT(*) = 0 THEN 0.0
                       ELSE COUNT(*) FILTER (WHERE qad.is_correct = false) * 1.0 / COUNT(*)
                   END AS "wrongRate"
            FROM quiz_answer_detail qad
            JOIN question question ON question.question_id = qad.question_id
            JOIN quiz_session qs ON qs.session_id = qad.session_id
            JOIN quiz q ON q.quiz_id = qs.quiz_id
            WHERE qad.deleted_at IS NULL
              AND question.deleted_at IS NULL
              AND q.deleted_at IS NULL
              AND qs.deleted_at IS NULL
              AND qad.created_at >= :from
              AND qad.created_at < :to
            GROUP BY qad.question_id, question.content, q.quiz_id, q.title
            HAVING COUNT(*) FILTER (WHERE qad.is_correct = false) > 0
            ORDER BY "wrongRate" DESC, "wrongAnswers" DESC, q.title ASC
            LIMIT :limit
            """, nativeQuery = true)
    List<DashboardTopWrongQuestionProjection> findTopWrongQuestionsForDashboard(
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("limit") int limit);

    @Query(value = """
            SELECT CAST(qad.question_id AS text) AS "questionId",
                   question.content AS "questionContent",
                   CAST(q.quiz_id AS text) AS "quizId",
                   q.title AS "quizTitle",
                   COUNT(*) FILTER (WHERE qad.is_correct = false) AS "wrongAnswers",
                   COUNT(*) AS "totalAnswers",
                   CASE
                       WHEN COUNT(*) = 0 THEN 0.0
                       ELSE COUNT(*) FILTER (WHERE qad.is_correct = false) * 1.0 / COUNT(*)
                   END AS "wrongRate"
            FROM quiz_answer_detail qad
            JOIN question question ON question.question_id = qad.question_id
            JOIN quiz_session qs ON qs.session_id = qad.session_id
            JOIN quiz q ON q.quiz_id = qs.quiz_id
            JOIN historical_context hc ON hc.context_id = q.context_id
            WHERE qad.deleted_at IS NULL
              AND question.deleted_at IS NULL
              AND q.deleted_at IS NULL
              AND hc.deleted_at IS NULL
              AND qs.deleted_at IS NULL
              AND qad.created_at >= :from
              AND qad.created_at < :to
              AND ((:isLocal = false AND hc.school_id IS NULL)
                   OR (:isLocal = true AND hc.school_id IS NOT NULL))
            GROUP BY qad.question_id, question.content, q.quiz_id, q.title
            HAVING COUNT(*) FILTER (WHERE qad.is_correct = false) > 0
            ORDER BY "wrongRate" DESC, "wrongAnswers" DESC, q.title ASC
            LIMIT :limit
            """, nativeQuery = true)
    List<DashboardTopWrongQuestionProjection> findTopWrongQuestionsForDashboardByScope(
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("isLocal") boolean isLocal,
            @Param("limit") int limit);

    @Query(value = """
            SELECT CAST(qad.question_id AS text) AS "questionId",
                   question.content AS "questionContent",
                   CAST(q.quiz_id AS text) AS "quizId",
                   q.title AS "quizTitle",
                   COUNT(*) FILTER (WHERE qad.is_correct = false) AS "wrongAnswers",
                   COUNT(*) AS "totalAnswers",
                   CASE
                       WHEN COUNT(*) = 0 THEN 0.0
                       ELSE COUNT(*) FILTER (WHERE qad.is_correct = false) * 1.0 / COUNT(*)
                   END AS "wrongRate"
            FROM quiz_answer_detail qad
            JOIN question question ON question.question_id = qad.question_id
            JOIN quiz_session qs ON qs.session_id = qad.session_id
            JOIN quiz q ON q.quiz_id = qs.quiz_id
            JOIN historical_context hc ON hc.context_id = q.context_id
            WHERE qad.deleted_at IS NULL
              AND question.deleted_at IS NULL
              AND q.deleted_at IS NULL
              AND hc.deleted_at IS NULL
              AND qs.deleted_at IS NULL
              AND qad.created_at >= :from
              AND qad.created_at < :to
              AND hc.school_id = :schoolId
            GROUP BY qad.question_id, question.content, q.quiz_id, q.title
            HAVING COUNT(*) FILTER (WHERE qad.is_correct = false) > 0
            ORDER BY "wrongRate" DESC, "wrongAnswers" DESC, q.title ASC
            LIMIT :limit
            """, nativeQuery = true)
    List<DashboardTopWrongQuestionProjection> findTopWrongQuestionsForDashboardBySchoolId(
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to,
            @Param("schoolId") UUID schoolId,
            @Param("limit") int limit);

    @Query(value = """
            SELECT CAST(qad.question_id AS text) AS "questionId",
                   question.content AS "questionContent",
                   CAST(q.quiz_id AS text) AS "quizId",
                   q.title AS "quizTitle",
                   COUNT(*) FILTER (WHERE qad.is_correct = false) AS "wrongAnswers",
                   COUNT(*) AS "totalAnswers",
                   CASE
                       WHEN COUNT(*) = 0 THEN 0.0
                       ELSE COUNT(*) FILTER (WHERE qad.is_correct = false) * 1.0 / COUNT(*)
                   END AS "wrongRate"
            FROM quiz_answer_detail qad
            JOIN question question ON question.question_id = qad.question_id
            JOIN quiz_session qs ON qs.session_id = qad.session_id
            JOIN quiz q ON q.quiz_id = qs.quiz_id
            WHERE qad.deleted_at IS NULL
              AND question.deleted_at IS NULL
              AND q.deleted_at IS NULL
              AND qs.deleted_at IS NULL
              AND qs.uid IN (:studentUids)
            GROUP BY qad.question_id, question.content, q.quiz_id, q.title
            HAVING COUNT(*) FILTER (WHERE qad.is_correct = false) > 0
            ORDER BY "wrongRate" DESC, "wrongAnswers" DESC, q.title ASC
            LIMIT :limit
            """, nativeQuery = true)
    List<DashboardTopWrongQuestionProjection> findTopWrongQuestionsByStudentUids(
            @Param("studentUids") java.util.Collection<UUID> studentUids,
            @Param("limit") int limit);

    @Query(value = """
            SELECT CAST(qad.question_id AS text) AS "questionId",
                   question.content AS "questionContent",
                   CAST(q.quiz_id AS text) AS "quizId",
                   q.title AS "quizTitle",
                   COUNT(*) FILTER (WHERE qad.is_correct = false) AS "wrongAnswers",
                   COUNT(*) AS "totalAnswers",
                   CASE
                       WHEN COUNT(*) = 0 THEN 0.0
                       ELSE COUNT(*) FILTER (WHERE qad.is_correct = false) * 1.0 / COUNT(*)
                   END AS "wrongRate"
            FROM quiz_answer_detail qad
            JOIN question question ON question.question_id = qad.question_id
            JOIN quiz_session qs ON qs.session_id = qad.session_id
            JOIN quiz q ON q.quiz_id = qs.quiz_id
            JOIN class_student cs ON cs.student_id = qs.uid
                AND cs.classroom_id = :classroomId
                AND cs.status = 'ACTIVE'
            JOIN assignment a ON a.classroom_id = :classroomId
                AND a.assignment_type = 'QUIZ_TEST'
                AND a.target_id = q.quiz_id
                AND a.deleted_at IS NULL
                AND a.status <> 'CANCELLED'
            WHERE qad.deleted_at IS NULL
              AND question.deleted_at IS NULL
              AND q.deleted_at IS NULL
              AND qs.deleted_at IS NULL
            GROUP BY qad.question_id, question.content, q.quiz_id, q.title
            HAVING COUNT(*) FILTER (WHERE qad.is_correct = false) > 0
            ORDER BY "wrongRate" DESC, "wrongAnswers" DESC, q.title ASC
            LIMIT :limit
            """, nativeQuery = true)
    List<DashboardTopWrongQuestionProjection> findTopWrongQuestionsByClassroomQuizzes(
            @Param("classroomId") UUID classroomId,
            @Param("limit") int limit);
}
