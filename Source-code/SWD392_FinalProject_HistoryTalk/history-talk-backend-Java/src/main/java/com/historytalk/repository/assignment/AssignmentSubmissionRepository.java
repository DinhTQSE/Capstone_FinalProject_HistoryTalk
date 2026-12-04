package com.historytalk.repository.assignment;

import com.historytalk.entity.assignment.AssignmentSubmission;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.repository.dashboard.AssignmentSubmissionStatsProjection;
import com.historytalk.repository.dashboard.StudentClassroomAssignmentStatsProjection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AssignmentSubmissionRepository extends JpaRepository<AssignmentSubmission, UUID> {

    @Query("SELECT s FROM AssignmentSubmission s JOIN FETCH s.assignment a JOIN FETCH a.classroom WHERE s.assignment.id = :assignmentId AND s.student.uid = :studentUid")
    Optional<AssignmentSubmission> findByAssignmentIdAndStudentUid(@Param("assignmentId") UUID assignmentId, @Param("studentUid") UUID studentUid);

    @Query("SELECT s FROM AssignmentSubmission s JOIN FETCH s.student WHERE s.assignment.id = :assignmentId")
    List<AssignmentSubmission> findByAssignmentId(@Param("assignmentId") UUID assignmentId);

    List<AssignmentSubmission> findByStudentUid(UUID studentUid);

    List<AssignmentSubmission> findByAssignmentIdInAndStudentUid(Collection<UUID> assignmentIds, UUID studentUid);

    long countByAssignmentIdAndStatus(UUID assignmentId, SubmissionStatus status);

    long countByAssignmentId(UUID assignmentId);

    List<AssignmentSubmission> findByAssignmentIdAndStatus(UUID assignmentId, SubmissionStatus status);

    boolean existsByChatSessionIdAndStatusIn(UUID chatSessionId, Collection<SubmissionStatus> statuses);

    @Query(
            value = "SELECT s FROM AssignmentSubmission s " +
                    "JOIN FETCH s.assignment a " +
                    "JOIN FETCH a.classroom c " +
                    "WHERE s.student.uid = :studentUid " +
                    "AND (a.status = 'ACTIVE' OR (a.status = 'ARCHIVED' AND s.status IN ('SUBMITTED', 'LATE_SUBMITTED', 'EXEMPTED'))) " +
                    "AND a.deletedAt IS NULL " +
                    "AND (:classroomId IS NULL OR c.id = :classroomId) " +
                    "AND (:status IS NULL OR s.status = :status)",
            countQuery = "SELECT COUNT(s) FROM AssignmentSubmission s " +
                         "JOIN s.assignment a " +
                         "WHERE s.student.uid = :studentUid " +
                         "AND (a.status = 'ACTIVE' OR (a.status = 'ARCHIVED' AND s.status IN ('SUBMITTED', 'LATE_SUBMITTED', 'EXEMPTED'))) " +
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
                COUNT(CASE WHEN s.status = 'MISSED' THEN 1 END) AS "missedCount"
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
                COUNT(CASE WHEN s.score IS NOT NULL THEN 1 END) AS "scoredCount",
                AVG(CAST(s.score AS double precision)) AS "avgAssignmentScore"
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
}
