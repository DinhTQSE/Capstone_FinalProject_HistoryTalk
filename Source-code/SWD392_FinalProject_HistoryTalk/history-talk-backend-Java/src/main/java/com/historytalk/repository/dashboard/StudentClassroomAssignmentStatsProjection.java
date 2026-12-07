package com.historytalk.repository.dashboard;

import java.util.UUID;

public interface StudentClassroomAssignmentStatsProjection {
    UUID getStudentUid();
    Long getTotalAssigned();
    Long getSubmittedCount();
    Long getLateSubmittedCount();
    Long getPendingCount();
    Long getOverduePendingCount();
    Long getScoredCount();
    Double getAvgAssignmentScore();
}
