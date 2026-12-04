package com.historytalk.dto.classroom;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromotionCandidatesResponse {

    private UUID sourceClassroomId;
    private String sourceClassName;
    private Integer sourceGradeLevel;
    private Integer sourceAcademicYear;
    private String sourceStatus;
    private int totalStudents;
    private int eligibleCount;
    private int alreadyInTargetCount;
    private int alreadyInOtherActiveClassCount;
    private int deactivatedCount;
    private List<PromotionCandidateResponse> candidates;
}
