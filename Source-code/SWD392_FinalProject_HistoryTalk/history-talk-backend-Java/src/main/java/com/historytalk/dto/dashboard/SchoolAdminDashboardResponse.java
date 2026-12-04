package com.historytalk.dto.dashboard;

import com.historytalk.entity.enums.EnterprisePackage;
import com.historytalk.entity.enums.SchoolStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SchoolAdminDashboardResponse {
    private UUID schoolId;
    private String schoolName;
    private String schoolCode;

    // Chu kỳ Gói Trường học (01/09 - 31/05) & Trạng thái Gia hạn
    private EnterprisePackage packageType;
    private Integer recommendedStudents;
    private SchoolStatus status;
    private LocalDate subscriptionStartDate;
    private LocalDate subscriptionEndDate;
    private Boolean renewedForNextYear;
    private EnterprisePackage nextPackageType;

    // Quy mô trường học
    private long totalClassrooms;
    private long totalTeachers;
    private long totalStudents;

    // Thống kê Quỹ Token Chung (Pure Shared Pool) & Định mức Ngày
    private int totalSchoolTokenQuota;
    private int unallocatedTokenQuota; // Quỹ chung còn lại của trường
    private int allocatedTokens;       // Tổng token đã tiêu thụ khỏi Quỹ chung
    private long tokensUsedByStudents; // Token tiêu thụ bởi học sinh
    private long tokensUsedByTeachers; // Token tiêu thụ bởi giáo viên
    private long tokensUsedTotal;      // Tổng token toàn trường đã sử dụng
    private double studentTokenUsagePercentage;
    private double teacherTokenUsagePercentage;
    private int defaultDailyStudentQuota;
    private int defaultDailyTeacherQuota;
    private double quotaUsagePercentage;
    private long pendingTokenBoostRequests;
    private long topupPaidOrders;
    private long topupTokensPurchased;
    private long topupAmountPaid;

    // Top các lớp học tiêu thụ nhiều token nhất trong trường
    @Builder.Default
    private List<ClassroomTokenUsageSummaryDto> topClassroomsByTokenUsage = new ArrayList<>();

    // Khen thưởng & Cần nhắc nhở toàn trường (School Admin)
    @Builder.Default
    private List<StudentRecognitionItem> topDiligentStudents = new ArrayList<>();

    @Builder.Default
    private List<StudentRecognitionItem> studentsNeedingAttention = new ArrayList<>();

    // Tỷ lệ hoàn thành bài tập toàn trường
    private AssignmentStats assignmentStats;

    // Thống kê đồng bộ theo chuẩn System Admin Dashboard (fit theo B2B & từng trường)
    private DashboardOverviewResponse.UserOverview users;
    private DashboardOverviewResponse.RoleOverview roles;
    private DashboardContentSummaryResponse content;
    private DashboardOverviewResponse.ChatOverview chat;
    @Builder.Default
    private List<DashboardOverviewResponse.TopCharacterOverview> topLocalCharacters = new ArrayList<>();
    private DashboardQuizAnalyticsResponse.QuizSummary quiz;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class StudentRecognitionItem {
        private UUID studentId;
        private String studentCode;
        private String fullName;
        private String email;
        private String userName;
        private UUID classroomId;
        private String className;
        private long totalAssigned;
        private long completedAssignments;
        private long onTimeAssignments;
        private long lateAssignments;
        private long overduePendingAssignments;
        private Double avgAssignmentScore;
        private long quizzesAttempted;
        private Double avgQuizScore;
        private long aiMessagesCount;
        private long tokensUsedTotal;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class AssignmentStats {
        private long totalSubmissions;
        private double completedRate;
        private double lateSubmittedRate;
        private double notStartedRate;
    }
}
