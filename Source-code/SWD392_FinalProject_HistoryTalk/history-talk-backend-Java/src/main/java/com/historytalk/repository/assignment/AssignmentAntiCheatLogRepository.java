package com.historytalk.repository.assignment;

import com.historytalk.entity.assignment.AssignmentAntiCheatLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public interface AssignmentAntiCheatLogRepository extends JpaRepository<AssignmentAntiCheatLog, UUID> {

    List<AssignmentAntiCheatLog> findBySubmissionIdOrderByLeftAtDesc(UUID submissionId);

    boolean existsBySubmissionIdAndLeftAt(UUID submissionId, LocalDateTime leftAt);
}
