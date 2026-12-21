package com.historytalk.repository.report;

import com.historytalk.entity.enums.MessageReportStatus;
import com.historytalk.entity.report.MessageReport;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface MessageReportRepository extends JpaRepository<MessageReport, UUID> {

    boolean existsByReporter_UidAndMessage_MessageIdAndStatusIn(
            UUID reporterUid, UUID messageId, java.util.Collection<MessageReportStatus> statuses);

    /** Row lock so two admins (or a double click) cannot handle the same report twice. */
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM MessageReport r WHERE r.id = :id")
    Optional<MessageReport> findByIdForUpdate(@Param("id") UUID id);

    @EntityGraph(attributePaths = {"reporter", "school", "schoolHandledBy", "systemHandledBy"})
    Page<MessageReport> findByReporter_UidOrderByCreatedAtDesc(UUID reporterUid, Pageable pageable);

    @EntityGraph(attributePaths = {"reporter", "school", "schoolHandledBy", "systemHandledBy"})
    @Query("SELECT r FROM MessageReport r " +
            "WHERE r.school.id = :schoolId " +
            "AND (:status IS NULL OR r.status = :status) " +
            "ORDER BY r.createdAt DESC")
    Page<MessageReport> findBySchoolIdAndStatus(
            @Param("schoolId") UUID schoolId,
            @Param("status") MessageReportStatus status,
            Pageable pageable);

    /** Reports that reached the system admin: sent there directly or escalated by a school admin. */
    @EntityGraph(attributePaths = {"reporter", "school", "schoolHandledBy", "systemHandledBy"})
    @Query("SELECT r FROM MessageReport r " +
            "WHERE (r.school IS NULL OR r.escalatedAt IS NOT NULL) " +
            "AND (:status IS NULL OR r.status = :status) " +
            "ORDER BY r.createdAt DESC")
    Page<MessageReport> findForSystemAdmin(
            @Param("status") MessageReportStatus status,
            Pageable pageable);
}
