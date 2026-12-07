package com.historytalk.repository.dashboard;

import java.util.UUID;

public interface SchoolStudentCompetitionProjection {

    UUID getStudentId();

    String getStudentCode();

    String getFullName();

    String getEmail();

    String getUserName();

    UUID getClassroomId();

    String getClassName();

    Long getTotalAssigned();

    Long getCompletedAssignments();

    Long getOnTimeAssignments();

    Long getLateAssignments();

    Long getOverduePendingAssignments();

    Double getAvgAssignmentScore();

    Long getAiMessagesCount();

    Long getTokensUsedTotal();
}
