package com.historytalk.dto.school;

import com.historytalk.entity.enums.EnterprisePackage;
import com.historytalk.entity.enums.SchoolStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SchoolResponse {

    private UUID id;
    private String name;
    private String schoolCode;
    private String address;
    private String contactEmail;
    private String contactPhone;
    private EnterprisePackage packageType;
    private Integer recommendedStudents;
    private Integer totalSchoolTokenQuota;
    private Integer unallocatedTokenQuota;
    private Integer defaultDailyStudentQuota;
    private Integer defaultDailyTeacherQuota;
    private LocalDate subscriptionStartDate;
    private LocalDate subscriptionEndDate;
    private Boolean renewedForNextYear;
    private EnterprisePackage nextPackageType;
    private Integer nextCustomTokenQuota;
    private LocalDate nextSubscriptionStartDate;
    private LocalDate nextSubscriptionEndDate;
    private Integer baseCustomTokenQuota;
    private Integer maxStudents;
    private Integer maxTeachers;
    private Boolean localHistoryPolicyAccepted;
    private LocalDateTime localHistoryPolicyAcceptedAt;
    private SchoolStatus status;
    private LocalDateTime createdAt;
}
