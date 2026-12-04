package com.historytalk.repository.dashboard;

import java.util.UUID;

public interface ClassroomLearningStatsProjection {

    UUID getClassroomId();

    Long getTotalAssignments();

    Long getTotalSubmissions();

    Long getCompletedSubmissions();

    Double getAvgAssignmentScore();
}
