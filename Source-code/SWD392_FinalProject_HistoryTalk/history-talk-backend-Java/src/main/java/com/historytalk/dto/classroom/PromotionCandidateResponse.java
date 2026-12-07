package com.historytalk.dto.classroom;

import com.historytalk.entity.enums.Gender;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromotionCandidateResponse {

    private UUID studentId;
    private String studentCode;
    private String userName;
    private String fullName;
    private String email;
    private LocalDate dob;
    private Gender gender;
    private String phoneNumber;
    private PromotionCandidateStatus eligibilityStatus;
    private UUID currentActiveClassroomId;
    private String currentActiveClassroomName;
    private String note;
}
