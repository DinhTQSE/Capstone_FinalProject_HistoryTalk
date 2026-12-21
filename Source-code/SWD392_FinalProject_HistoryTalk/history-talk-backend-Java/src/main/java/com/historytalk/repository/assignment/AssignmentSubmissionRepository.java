package com.historytalk.repository.assignment;

import com.historytalk.entity.assignment.AssignmentSubmission;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.repository.dashboard.AssignmentSubmissionStatsProjection;
import com.historytalk.repository.dashboard.ClassroomLearningStatsProjection;
import com.historytalk.repository.dashboard.SchoolStudentCompetitionProjection;
import com.historytalk.repository.dashboard.StudentClassroomAssignmentStatsProjection;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AssignmentSubmissionRepository extends JpaRepository<AssignmentSubmission, UUID> {

    @Query("SELECT s FROM AssignmentSubmission s JOIN FETCH s.assignment a JOIN FETCH a.classroom LEFT JOIN FETCH s.quizSession WHERE s.assignment.id = :assignmentId AND s.student.uid = :studentUid")
    Optional<AssignmentSubmission> findByAssignmentIdAndStudentUid(@Param("assignmentId") UUID assignmentId, @Param("studentUid") UUID studentUid);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM AssignmentSubmission s JOIN FETCH s.assignment a JOIN FETCH a.classroom LEFT JOIN FETCH s.quizSession WHERE s.assignment.id = :assignmentId AND s.student.uid = :studentUid")
    Optional<AssignmentSubmission> findByAssignmentIdAndStudentUidForUpdate(@Param("assignmentId") UUID assignmentId, @Param("studentUid") UUID studentUid);

    @Query("SELECT s FROM AssignmentSubmission s JOIN FETCH s.student LEFT JOIN FETCH s.quizSession WHERE s.assignment.id = :assignmentId")
    List<AssignmentSubmission> findByAssignmentId(@Param("assignmentId") UUID assignmentId);

    @Query("SELECT s FROM AssignmentSubmission s JOIN FETCH s.student WHERE s.id = :submissionId AND s.assignment.id = :assignmentId")
    Optional<AssignmentSubmission> findByIdAndAssignmentId(@Param("submissionId") UUID submissionId, @Param("assignmentId") UUID assignmentId);

    /** Quiz submissions still being worked on, for the job that closes the timed-out ones. */
    @Query("SELECT s.id FROM AssignmentSubmission s JOIN s.assignment a " +
            "WHERE s.status = com.historytalk.entity.enums.SubmissionStatus.IN_PROGRESS " +
            "AND a.assignmentType = com.historytalk.entity.enums.AssignmentType.QUIZ_TEST " +
            "AND a.deletedAt IS NULL " +
            "AND a.status <> com.historytalk.entity.enums.AssignmentStatus.CANCELLED")
    List<UUID> findInProgressQuizSubmissionIds();

    List<AssignmentSubmission> findByStudentUid(UUID studentUid);

    List<AssignmentSubmission> findByAssignmentIdInAndStudentUid(Collection<UUID> assignmentIds, UUID studentUid);

    long countByAssignmentIdAndStatus(UUID assignmentId, SubmissionStatus status);

    long countByAssignmentId(UUID assignmentId);

    List<AssignmentSubmission> findByAssignmentIdAndStatus(UUID assignmentId, SubmissionStatus status);

    boolean existsByChatSessionIdAndStatusIn(UUID chatSessionId, Collection<SubmissionStatus> statuses);

    boolean existsByExamSessionIdAndStatusIn(UUID examSessionId, Collection<SubmissionStatus> statuses);

    boolean existsByAssignmentIdAndStatusNotIn(UUID assignmentId, Collection<SubmissionStatus> statuses);

    @Query("SELECT COUNT(s) FROM AssignmentSubmission s " +
           "WHERE s.assignment.classroom.id IN :classroomIds " +
           "AND s.assignment.deletedAt IS NULL " +
           "AND s.assignment.status <> :cancelledStatus " +
           "AND s.status IN :pendingStatuses")
    long countUnsubmittedByClassroomIds(
            @Param("classroomIds") Collection<UUID> classroomIds,
            @Param("pendingStatuses") Collection<SubmissionStatus> pendingStatuses,
            @Param("cancelledStatus") AssignmentStatus cancelledStatus);

    boolean existsByAssignmentIdAndStudentUid(UUID assignmentId, UUID studentUid);

    @Modifying
    @Query("UPDATE AssignmentSubmission s " +
           "SET s.status = com.historytalk.entity.enums.SubmissionStatus.EXEMPTED " +
           "WHERE s.student.uid = :studentUid " +
           "AND s.assignment.classroom.id = :classroomId " +
           "AND s.assignment.deletedAt IS NULL " +
           "AND s.assignment.status = com.historytalk.entity.enums.AssignmentStatus.ACTIVE " +
           "AND s.status IN :pendingStatuses")
    int exemptUnsubmittedByStudentAndClassroom(
            @Param("studentUid") UUID studentUid,
            @Param("classroomId") UUID classroomId,
            @Param("pendingStatuses") Collection<SubmissionStatus> pendingStatuses);

    @Modifying
    @Query("UPDATE AssignmentSubmission s " +
           "SET s.status = :missedStatus, s.score = :zeroScore " +
           "WHERE s.assignment.classroom.id IN :classroomIds " +
           "AND s.assignment.deletedAt IS NULL " +
           "AND s.assignment.status <> :cancelledStatus " +
           "AND s.status IN :pendingStatuses")
    int finalizeUnsubmittedByClassroomIds(
            @Param("classroomIds") Collection<UUID> classroomIds,
            @Param("pendingStatuses") Collection<SubmissionStatus> pendingStatuses,
            @Param("cancelledStatus") AssignmentStatus cancelledStatus,
            @Param("missedStatus") SubmissionStatus missedStatus,
            @Param("zeroScore") BigDecimal zeroScore);

    @Query(
            value = "SELECT s FROM AssignmentSubmission s " +
                    "JOIN FETCH s.assignment a " +
                    "JOIN FETCH a.classroom c " +
                    "WHERE s.student.uid = :studentUid " +
                    "AND (a.status = 'ACTIVE' OR (a.status = 'ARCHIVED' AND s.status IN ('SUBMITTED', 'LATE_SUBMITTED', 'MISSED', 'EXEMPTED', 'INVALIDATED'))) " +
                    "AND a.deletedAt IS NULL " +
                    "AND (:classroomId IS NULL OR c.id = :classroomId) " +
                    "AND (:status IS NULL OR s.status = :status)",
            countQuery = "SELECT COUNT(s) FROM AssignmentSubmission s " +
                         "JOIN s.assignment a " +
                         "WHERE s.student.uid = :studentUid " +
                         "AND (a.status = 'ACTIVE' OR (a.status = 'ARCHIVED' AND s.status IN ('SUBMITTED', 'LATE_SUBMITTED', 'MISSED', 'EXEMPTED', 'INVALIDATED'))) " +
                         "AND a.deletedAt IS NULL " +
                         "AND (:classroomId IS NULL OR a.classroom.id = :classroomId) " +
                         "AND (:status IS NULL OR s.status = :status)"
    )
    Page<AssignmentSubmission> findStudentSubmissions(
            @Param("studentUid") UUID studentUid,
            @Param("classroomId") UUID classroomId,
            @Param("status") SubmissionStatus status,
            Pageable pageable);

    @Query(value = """
            SELECT
                COUNT(s.id) AS "totalSubmissions",
                COUNT(CASE WHEN s.status = 'SUBMITTED' THEN 1 END) AS "submittedCount",
                COUNT(CASE WHEN s.status = 'LATE_SUBMITTED' THEN 1 END) AS "lateSubmittedCount",
                COUNT(CASE WHEN s.status = 'NOT_STARTED' THEN 1 END) AS "notStartedCount",
                COUNT(CASE WHEN s.status = 'IN_PROGRESS' THEN 1 END) AS "inProgressCount",
                COUNT(CASE WHEN s.status = 'MISSED' THEN 1 END) AS "missedCount"
            FROM assignment_submission s
            JOIN assignment a ON a.id = s.assignment_id
            JOIN classroom c ON c.id = a.classroom_id
            WHERE c.school_id = :schoolId
              AND c.status = 'ACTIVE'
              AND a.status <> 'CANCELLED'
              AND a.deleted_at IS NULL
              AND c.deleted_at IS NULL
            """, nativeQuery = true)
    AssignmentSubmissionStatsProjection getSubmissionStatsBySchoolId(@Param("schoolId") UUID schoolId);

    @Query(value = """
            SELECT
                COUNT(s.id) AS "totalSubmissions",
                COUNT(CASE WHEN s.status = 'SUBMITTED' THEN 1 END) AS "submittedCount",
                COUNT(CASE WHEN s.status = 'LATE_SUBMITTED' THEN 1 END) AS "lateSubmittedCount",
                COUNT(CASE WHEN s.status = 'NOT_STARTED' THEN 1 END) AS "notStartedCount",
                COUNT(CASE WHEN s.status = 'IN_PROGRESS' THEN 1 END) AS "inProgressCount",
                COUNT(CASE WHEN s.status = 'MISSED' THEN 1 END) AS "missedCount"
            FROM assignment_submission s
            JOIN assignment a ON a.id = s.assignment_id
            WHERE a.classroom_id = :classroomId
              AND a.status <> 'CANCELLED'
              AND a.deleted_at IS NULL
            """, nativeQuery = true)
    AssignmentSubmissionStatsProjection getSubmissionStatsByClassroomId(@Param("classroomId") UUID classroomId);

    @Query(value = """
            SELECT
                s.assignment_id AS "assignmentId",
                COUNT(s.id) AS "totalSubmissions",
                COUNT(CASE WHEN s.status = 'SUBMITTED' THEN 1 END) AS "submittedCount",
                COUNT(CASE WHEN s.status = 'LATE_SUBMITTED' THEN 1 END) AS "lateSubmittedCount",
                COUNT(CASE WHEN s.status = 'NOT_STARTED' THEN 1 END) AS "notStartedCount",
                COUNT(CASE WHEN s.status = 'IN_PROGRESS' THEN 1 END) AS "inProgressCount",
                COUNT(CASE WHEN s.status = 'MISSED' THEN 1 END) AS "missedCount",
                COUNT(CASE WHEN s.status = 'EXEMPTED' THEN 1 END) AS "exemptedCount"
            FROM assignment_submission s
            WHERE s.assignment_id IN (:assignmentIds)
            GROUP BY s.assignment_id
            """, nativeQuery = true)
    List<AssignmentSubmissionBatchStatsProjection> getSubmissionStatsByAssignmentIds(@Param("assignmentIds") Collection<UUID> assignmentIds);

    @Query(value = """
            SELECT
                s.student_id AS "studentUid",
                COUNT(s.id) AS "totalAssigned",
                COUNT(CASE WHEN s.status = 'SUBMITTED' THEN 1 END) AS "submittedCount",
                COUNT(CASE WHEN s.status = 'LATE_SUBMITTED' THEN 1 END) AS "lateSubmittedCount",
                COUNT(CASE WHEN s.status IN ('NOT_STARTED', 'IN_PROGRESS', 'MISSED') THEN 1 END) AS "pendingCount",
                COUNT(CASE WHEN s.status IN ('NOT_STARTED', 'IN_PROGRESS', 'MISSED') AND a.deadline < :now THEN 1 END) AS "overduePendingCount",
                COUNT(CASE
                    WHEN (CASE
                            WHEN a.assignment_type = 'QUIZ_TEST' THEN CAST(s.score AS double precision)
                            WHEN a.assignment_type = 'AI_CHAT_ROLEPLAY' THEN
                                CASE
                                    WHEN s.status IN ('INVALIDATED', 'MISSED') THEN CAST(s.score AS double precision)
                                    ELSE CAST(COALESCE(s.exam_score, s.score) AS double precision)
                                END
                            ELSE NULL
                          END) IS NOT NULL THEN 1
                END) AS "scoredCount",
                AVG(CASE
                    WHEN a.assignment_type = 'QUIZ_TEST' THEN CAST(s.score AS double precision)
                    WHEN a.assignment_type = 'AI_CHAT_ROLEPLAY' THEN
                        CASE
                            WHEN s.status IN ('INVALIDATED', 'MISSED') THEN CAST(s.score AS double precision)
                            ELSE CAST(COALESCE(s.exam_score, s.score) AS double precision)
                        END
                    ELSE NULL
                END) AS "avgAssignmentScore"
            FROM assignment_submission s
            JOIN assignment a ON a.id = s.assignment_id
            WHERE a.classroom_id = :classroomId
              AND a.deleted_at IS NULL
              AND a.status <> 'CANCELLED'
              AND s.student_id IN (:studentUids)
            GROUP BY s.student_id
            """, nativeQuery = true)
    List<StudentClassroomAssignmentStatsProjection> getStudentAssignmentStatsByClassroomId(
            @Param("classroomId") UUID classroomId,
            @Param("studentUids") Collection<UUID> studentUids,
            @Param("now") LocalDateTime now);

    @Query(value = """
            SELECT
                a.classroom_id AS "classroomId",
                COUNT(DISTINCT a.id) AS "totalAssignments",
                COUNT(s.id) AS "totalSubmissions",
                COUNT(CASE WHEN s.status IN ('SUBMITTED', 'LATE_SUBMITTED') THEN 1 END) AS "completedSubmissions",
                AVG(CASE
                    WHEN a.assignment_type = 'QUIZ_TEST' THEN CAST(s.score AS double precision)
                    WHEN a.assignment_type = 'AI_CHAT_ROLEPLAY' THEN
                        CASE
                            WHEN s.status IN ('INVALIDATED', 'MISSED') THEN CAST(s.score AS double precision)
                            ELSE CAST(COALESCE(s.exam_score, s.score) AS double precision)
                        END
                    ELSE NULL
                END) AS "avgAssignmentScore"
            FROM assignment_submission s
            JOIN assignment a ON a.id = s.assignment_id
            WHERE a.classroom_id IN (:classroomIds)
              AND a.deleted_at IS NULL
              AND a.status <> 'CANCELLED'
            GROUP BY a.classroom_id
            """, nativeQuery = true)
    List<ClassroomLearningStatsProjection> getClassroomLearningStatsByClassroomIds(
            @Param("classroomIds") Collection<UUID> classroomIds);

    @Query(value = """
            SELECT
                u.uid AS "studentId",
                u.student_code AS "studentCode",
                u.full_name AS "fullName",
                u.email AS "email",
                u.user_name AS "userName",
                (SELECT c.id
                 FROM class_student cs
                 JOIN classroom c ON c.id = cs.classroom_id
                 WHERE cs.student_id = u.uid
                   AND cs.status = 'ACTIVE'
                   AND c.deleted_at IS NULL
                 ORDER BY CASE WHEN UPPER(COALESCE(c.status, 'ACTIVE')) = 'ACTIVE' THEN 0 ELSE 1 END,
                          c.academic_year DESC,
                          c.created_at DESC
                 LIMIT 1) AS "classroomId",
                (SELECT c.class_name
                 FROM class_student cs
                 JOIN classroom c ON c.id = cs.classroom_id
                 WHERE cs.student_id = u.uid
                   AND cs.status = 'ACTIVE'
                   AND c.deleted_at IS NULL
                 ORDER BY CASE WHEN UPPER(COALESCE(c.status, 'ACTIVE')) = 'ACTIVE' THEN 0 ELSE 1 END,
                          c.academic_year DESC,
                          c.created_at DESC
                 LIMIT 1) AS "className",
                COALESCE(sub.total_assigned, 0) AS "totalAssigned",
                COALESCE(sub.completed_assignments, 0) AS "completedAssignments",
                COALESCE(sub.on_time_assignments, 0) AS "onTimeAssignments",
                COALESCE(sub.late_assignments, 0) AS "lateAssignments",
                COALESCE(sub.overdue_pending_assignments, 0) AS "overduePendingAssignments",
                sub.avg_assignment_score AS "avgAssignmentScore",
                COALESCE(msg.ai_messages_count, 0) AS "aiMessagesCount",
                COALESCE(msg.tokens_used_total, 0) AS "tokensUsedTotal"
            FROM "user" u
            LEFT JOIN (
                SELECT
                    s.student_id,
                    COUNT(s.id) AS total_assigned,
                    COUNT(CASE WHEN s.status IN ('SUBMITTED', 'LATE_SUBMITTED') THEN 1 END) AS completed_assignments,
                    COUNT(CASE WHEN s.status = 'SUBMITTED' THEN 1 END) AS on_time_assignments,
                    COUNT(CASE WHEN s.status = 'LATE_SUBMITTED' THEN 1 END) AS late_assignments,
                    COUNT(CASE WHEN s.status IN ('NOT_STARTED', 'IN_PROGRESS', 'MISSED') AND a.deadline < :now THEN 1 END) AS overdue_pending_assignments,
                    AVG(CASE
                        WHEN a.assignment_type = 'QUIZ_TEST' THEN CAST(s.score AS double precision)
                        WHEN a.assignment_type = 'AI_CHAT_ROLEPLAY' THEN
                            CASE
                                WHEN s.status IN ('INVALIDATED', 'MISSED') THEN CAST(s.score AS double precision)
                                ELSE CAST(COALESCE(s.exam_score, s.score) AS double precision)
                            END
                        ELSE NULL
                    END) AS avg_assignment_score
                FROM assignment_submission s
                JOIN assignment a ON a.id = s.assignment_id
                JOIN classroom c ON c.id = a.classroom_id
                WHERE c.school_id = :schoolId
                  AND c.status = 'ACTIVE'
                  AND c.deleted_at IS NULL
                  AND a.deleted_at IS NULL
                  AND a.status <> 'CANCELLED'
                GROUP BY s.student_id
            ) sub ON sub.student_id = u.uid
            LEFT JOIN (
                SELECT
                    cs.uid AS student_uid,
                    COUNT(m.message_id) AS ai_messages_count,
                    COALESCE(SUM(COALESCE(m.token, 0)), 0) AS tokens_used_total
                FROM message m
                JOIN chat_session cs ON cs.session_id = m.session_id
                WHERE m.deleted_at IS NULL
                  AND cs.deleted_at IS NULL
                GROUP BY cs.uid
            ) msg ON msg.student_uid = u.uid
            WHERE u.school_id = :schoolId
              AND u.role = 'SCHOOL_STUDENT'
              AND u.deleted_at IS NULL
              AND (u.account_status IS NULL OR u.account_status <> 'DEACTIVATED')
            """, nativeQuery = true)
    List<SchoolStudentCompetitionProjection> getSchoolStudentCompetitionStats(
            @Param("schoolId") UUID schoolId,
            @Param("now") LocalDateTime now);
}
