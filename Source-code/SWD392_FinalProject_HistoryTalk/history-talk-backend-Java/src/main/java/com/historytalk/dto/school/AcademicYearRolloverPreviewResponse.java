package com.historytalk.dto.school;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AcademicYearRolloverPreviewResponse {

    private UUID schoolId;
    private Integer academicYear;
    private Integer activeClassroomsCount;
    private Integer openAssignmentsCount;
    private Integer unsubmittedSubmissionsCount;
    private Integer activeStudentsCount;
    private Integer estimatedGraduatingStudentsCount;
}
