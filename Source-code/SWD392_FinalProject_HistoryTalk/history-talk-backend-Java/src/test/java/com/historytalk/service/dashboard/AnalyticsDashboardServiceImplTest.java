package com.historytalk.service.dashboard;

import com.historytalk.dto.dashboard.*;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.PaymentOrderStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.payment.PaymentOrder;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.UserTier;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.entity.quiz.QuizSession;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.*;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
import com.historytalk.repository.dashboard.DashboardTopWrongQuestionProjection;
import com.historytalk.repository.dashboard.DashboardUserTopCharacterProjection;
import com.historytalk.repository.dashboard.StudentQuizSummaryProjection;
import com.historytalk.repository.dashboard.StudentMessageCountProjection;
import com.historytalk.repository.payment.PaymentOrderRepository;
import com.historytalk.repository.payment.UserTierRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AnalyticsDashboardServiceImplTest {

    @Mock
    private SchoolRepository schoolRepository;

    @Mock
    private ClassroomRepository classroomRepository;

    @Mock
    private ClassStudentRepository classStudentRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private HistoricalContextRepository historicalContextRepository;

    @Mock
    private CharacterRepository characterRepository;

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private ChatSessionRepository chatSessionRepository;

    @Mock
    private QuizRepository quizRepository;

    @Mock
    private QuizSessionRepository quizSessionRepository;

    @Mock
    private QuizAnswerDetailRepository quizAnswerDetailRepository;

    @Mock
    private MessageRepository messageRepository;

    @Mock
    private PaymentOrderRepository paymentOrderRepository;

    @Mock
    private UserTierRepository userTierRepository;

    @Mock
    private com.historytalk.repository.school.TokenBoostRequestRepository tokenBoostRequestRepository;

    @Mock
    private com.historytalk.repository.assignment.AssignmentSubmissionRepository assignmentSubmissionRepository;

    @InjectMocks
    private AnalyticsDashboardServiceImpl dashboardService;

    private UUID schoolId;
    private School school;
    private User teacherUser;
    private User studentUser;
    private User customerUser;
    private UserPrincipal teacherPrincipal;
    private UserPrincipal studentPrincipal;
    private UserPrincipal customerPrincipal;

    @BeforeEach
    void setUp() {
        schoolId = UUID.randomUUID();
        school = School.builder()
                .id(schoolId)
                .name("THPT Chu Văn An")
                .schoolCode("CVA")
                .packageType(com.historytalk.entity.enums.EnterprisePackage.ENTERPRISE_SMALL)
                .status(com.historytalk.entity.enums.SchoolStatus.ACTIVE)
                .subscriptionStartDate(java.time.LocalDate.of(2025, 9, 1))
                .subscriptionEndDate(java.time.LocalDate.of(2026, 5, 31))
                .renewedForNextYear(true)
                .nextPackageType(com.historytalk.entity.enums.EnterprisePackage.ENTERPRISE_MEDIUM)
                .totalSchoolTokenQuota(100000)
                .unallocatedTokenQuota(40000)
                .defaultDailyStudentQuota(1000)
                .build();

        teacherUser = User.builder()
                .uid(UUID.randomUUID())
                .userName("cva_gv_01")
                .fullName("Nguyễn Thị Mai")
                .role(UserRole.TEACHER)
                .school(school)
                .build();

        studentUser = User.builder()
                .uid(UUID.randomUUID())
                .userName("cva_hs_01")
                .fullName("Trần Quốc Dinh")
                .studentCode("HS1001")
                .role(UserRole.SCHOOL_STUDENT)
                .school(school)
                .dailyTokensUsed(300)
                .dailyBonusTokens(500)
                .lastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC))
                .token(1200)
                .build();

        customerUser = User.builder()
                .uid(UUID.randomUUID())
                .userName("customer_b2c")
                .email("customer@example.com")
                .role(UserRole.CUSTOMER)
                .token(1500)
                .build();

        teacherPrincipal = new UserPrincipal(teacherUser);
        studentPrincipal = new UserPrincipal(studentUser);
        customerPrincipal = new UserPrincipal(customerUser);
    }

    @Test
    @DisplayName("US-SP6-06: getSchoolAdminDashboard returns accurate school statistics, subscription cycle, and shared token pool")
    void getSchoolAdminDashboard_Success() {
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(classroomRepository.countBySchoolIdAndDeletedAtIsNull(schoolId)).thenReturn(12L);
        when(userRepository.countBySchoolIdAndRole(schoolId, UserRole.TEACHER)).thenReturn(25L);
        when(userRepository.countBySchoolIdAndRole(schoolId, UserRole.SCHOOL_STUDENT)).thenReturn(450L);
        when(messageRepository.sumTokensUsedBySchoolStudents(schoolId)).thenReturn(15000L);
        when(messageRepository.sumTokensUsedBySchoolTeachers(schoolId)).thenReturn(5000L);
        when(classroomRepository.findTopClassroomsByTokenUsage(eq(schoolId), any(LocalDateTime.class), eq(5)))
                .thenReturn(Collections.emptyList());
        when(tokenBoostRequestRepository.countBySchool_IdAndStatus(
                schoolId, com.historytalk.entity.enums.TokenBoostRequestStatus.PENDING)).thenReturn(3L);

        com.historytalk.repository.dashboard.AssignmentSubmissionStatsProjection stats =
                mock(com.historytalk.repository.dashboard.AssignmentSubmissionStatsProjection.class);
        when(stats.getTotalSubmissions()).thenReturn(120L);
        when(stats.getSubmittedCount()).thenReturn(90L);
        when(stats.getLateSubmittedCount()).thenReturn(18L);
        when(stats.getNotStartedCount()).thenReturn(12L);
        when(assignmentSubmissionRepository.getSubmissionStatsBySchoolId(schoolId)).thenReturn(stats);

        SchoolAdminDashboardResponse response = dashboardService.getSchoolAdminDashboard(schoolId);

        assertNotNull(response);
        assertEquals(schoolId, response.getSchoolId());
        assertEquals("THPT Chu Văn An", response.getSchoolName());
        assertEquals("CVA", response.getSchoolCode());
        assertEquals(com.historytalk.entity.enums.EnterprisePackage.ENTERPRISE_SMALL, response.getPackageType());
        assertEquals(600, response.getRecommendedStudents());
        assertEquals(com.historytalk.entity.enums.SchoolStatus.ACTIVE, response.getStatus());
        assertEquals(java.time.LocalDate.of(2025, 9, 1), response.getSubscriptionStartDate());
        assertEquals(java.time.LocalDate.of(2026, 5, 31), response.getSubscriptionEndDate());
        assertTrue(response.getRenewedForNextYear());
        assertEquals(12L, response.getTotalClassrooms());
        assertEquals(25L, response.getTotalTeachers());
        assertEquals(450L, response.getTotalStudents());
        assertEquals(100000, response.getTotalSchoolTokenQuota());
        assertEquals(40000, response.getUnallocatedTokenQuota());
        assertEquals(60000, response.getAllocatedTokens());
        assertEquals(15000L, response.getTokensUsedByStudents());
        assertEquals(5000L, response.getTokensUsedByTeachers());
        assertEquals(20000L, response.getTokensUsedTotal());
        assertEquals(75.0, response.getStudentTokenUsagePercentage());
        assertEquals(25.0, response.getTeacherTokenUsagePercentage());
        assertEquals(1000, response.getDefaultDailyStudentQuota());
        assertEquals(3L, response.getPendingTokenBoostRequests());
        assertNotNull(response.getAssignmentStats());
        assertEquals(120L, response.getAssignmentStats().getTotalSubmissions());
        assertEquals(75.0, response.getAssignmentStats().getCompletedRate());
        assertEquals(15.0, response.getAssignmentStats().getLateSubmittedRate());
        assertEquals(10.0, response.getAssignmentStats().getNotStartedRate());
    }

    @Test
    @DisplayName("getClassroomsTokenUsage: Lấy danh sách thống kê token theo lớp thành công")
    void getClassroomsTokenUsage_Success() {
        when(schoolRepository.existsById(schoolId)).thenReturn(true);
        when(messageRepository.sumTokensUsedBySchoolStudents(schoolId)).thenReturn(15000L);
        when(messageRepository.sumTokensUsedBySchoolTeachers(schoolId)).thenReturn(5000L);

        com.historytalk.repository.dashboard.ClassroomTokenUsageProjection proj = mock(com.historytalk.repository.dashboard.ClassroomTokenUsageProjection.class);
        UUID cId = UUID.randomUUID();
        when(proj.getClassroomId()).thenReturn(cId);
        when(proj.getClassName()).thenReturn("10A1");
        when(proj.getClassCode()).thenReturn("CVA-10A1-2026");
        when(proj.getGradeLevel()).thenReturn(10);
        when(proj.getAcademicYear()).thenReturn(2026);
        when(proj.getStatus()).thenReturn("ACTIVE");
        when(proj.getTeacherName()).thenReturn("Thầy A");
        when(proj.getStudentCount()).thenReturn(35L);
        when(proj.getTokensUsedTotal()).thenReturn(10000L);
        when(proj.getTokensUsedToday()).thenReturn(500L);

        org.springframework.data.domain.Page<com.historytalk.repository.dashboard.ClassroomTokenUsageProjection> page =
                new org.springframework.data.domain.PageImpl<>(List.of(proj), org.springframework.data.domain.PageRequest.of(0, 10), 1);

        when(classroomRepository.findClassroomTokenUsageList(
                eq(schoolId), any(LocalDateTime.class), any(), any(), any(), any(), any()))
                .thenReturn(page);

        com.historytalk.dto.PaginatedResponse<ClassroomTokenUsageSummaryDto> response =
                dashboardService.getClassroomsTokenUsage(schoolId, 2026, 10, "ACTIVE", null, org.springframework.data.domain.PageRequest.of(0, 10));

        assertNotNull(response);
        assertEquals(1L, response.getTotalElements());
        assertEquals("10A1", response.getContent().get(0).getClassName());
        assertEquals(10000L, response.getContent().get(0).getTokensUsedTotal());
        assertEquals(50.0, response.getContent().get(0).getPercentageOfSchoolUsage());

        org.mockito.ArgumentCaptor<Pageable> classPageableCaptor = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(classroomRepository).findClassroomTokenUsageList(
                eq(schoolId), any(LocalDateTime.class), eq(2026), eq(10), eq("ACTIVE"), any(), classPageableCaptor.capture());
        assertFalse(classPageableCaptor.getValue().getSort().isSorted());
    }

    @Test
    @DisplayName("getClassroomsTokenUsage: When schoolId is null, resolves from security context and succeeds without throwing null id")
    void getClassroomsTokenUsage_NullSchoolId_ResolvesFromSecurityContext() {
        org.springframework.security.core.Authentication auth = mock(org.springframework.security.core.Authentication.class);
        com.historytalk.security.AuthenticatedPrincipal ap = new com.historytalk.security.AuthenticatedPrincipal("admin@school.com", teacherUser.getUid().toString(), "SCHOOL_ADMIN");
        when(auth.getPrincipal()).thenReturn(ap);
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(auth);

        when(userRepository.findById(teacherUser.getUid())).thenReturn(Optional.of(teacherUser));
        when(schoolRepository.existsById(schoolId)).thenReturn(true);
        when(messageRepository.sumTokensUsedBySchoolStudents(schoolId)).thenReturn(1000L);
        when(messageRepository.sumTokensUsedBySchoolTeachers(schoolId)).thenReturn(500L);

        when(classroomRepository.findClassroomTokenUsageList(eq(schoolId), any(), any(), any(), any(), any(), any()))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(Collections.emptyList()));

        com.historytalk.dto.PaginatedResponse<ClassroomTokenUsageSummaryDto> res =
                dashboardService.getClassroomsTokenUsage(null, null, null, null, null, org.springframework.data.domain.PageRequest.of(0, 10));

        assertNotNull(res);
        verify(schoolRepository).existsById(schoolId);
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("getClassroomStudentsTokenUsage: Lấy chi tiết token học sinh trong lớp thành công")
    void getClassroomStudentsTokenUsage_Success() {
        Classroom classroom = Classroom.builder()
                .id(UUID.randomUUID())
                .school(school)
                .teacher(teacherUser)
                .dailyTokenQuota(2000)
                .build();
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroom.getId(), schoolId))
                .thenReturn(Optional.of(classroom));

        com.historytalk.repository.dashboard.StudentTokenUsageDetailProjection sproj = mock(com.historytalk.repository.dashboard.StudentTokenUsageDetailProjection.class);
        UUID sId = UUID.randomUUID();
        when(sproj.getStudentId()).thenReturn(sId);
        when(sproj.getStudentCode()).thenReturn("HS001");
        when(sproj.getFullName()).thenReturn("Nguyễn Văn An");
        when(sproj.getTokensUsedTotal()).thenReturn(5000L);
        when(sproj.getDailyTokensUsed()).thenReturn(300);
        when(sproj.getDailyBonusTokens()).thenReturn(200);
        when(sproj.getMessageCount()).thenReturn(12L);

        org.springframework.data.domain.Page<com.historytalk.repository.dashboard.StudentTokenUsageDetailProjection> page =
                new org.springframework.data.domain.PageImpl<>(List.of(sproj), org.springframework.data.domain.PageRequest.of(0, 20), 1);

        when(classStudentRepository.findStudentTokenUsageInClassroom(
                eq(classroom.getId()), any(LocalDateTime.class), any(), any()))
                .thenReturn(page);

        com.historytalk.dto.PaginatedResponse<StudentTokenUsageDetailDto> response =
                dashboardService.getClassroomStudentsTokenUsage(classroom.getId(), null,
                        org.springframework.data.domain.PageRequest.of(0, 20, org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "tokensUsedTotal")),
                        teacherPrincipal);

        assertNotNull(response);
        assertEquals(1L, response.getTotalElements());
        StudentTokenUsageDetailDto dto = response.getContent().get(0);
        assertEquals("HS001", dto.getStudentCode());
        assertEquals(5000L, dto.getTokensUsedTotal());
        assertEquals(300L, dto.getTokensUsedToday());
        assertEquals(2000L, dto.getDailyTokenLimit());
        assertEquals(200L, dto.getDailyBonusTokens());
        // Remaining = min((2000 + 200 - 300), unallocated 40000) = 1900
        assertEquals(1900L, dto.getEffectiveRemainingToday());

        org.mockito.ArgumentCaptor<Pageable> studentPageableCaptor = org.mockito.ArgumentCaptor.forClass(Pageable.class);
        verify(classStudentRepository).findStudentTokenUsageInClassroom(eq(classroom.getId()), any(LocalDateTime.class), any(), studentPageableCaptor.capture());
        assertFalse(studentPageableCaptor.getValue().getSort().isSorted());
    }

    @Test
    @DisplayName("getTeacherClassesOverview: Lấy tổng quan các lớp của giáo viên thành công")
    void getTeacherClassesOverview_Success() {
        when(userRepository.findById(teacherUser.getUid())).thenReturn(Optional.of(teacherUser));

        com.historytalk.repository.dashboard.ClassroomTokenUsageProjection proj = mock(com.historytalk.repository.dashboard.ClassroomTokenUsageProjection.class);
        when(proj.getClassroomId()).thenReturn(UUID.randomUUID());
        when(proj.getClassName()).thenReturn("10A1");
        when(proj.getStudentCount()).thenReturn(30L);
        when(proj.getTokensUsedTotal()).thenReturn(8000L);

        when(classroomRepository.findClassroomsTokenUsageForTeacher(eq(schoolId), eq(teacherUser.getUid()), any(LocalDateTime.class)))
                .thenReturn(List.of(proj));

        TeacherClassesOverviewResponse response = dashboardService.getTeacherClassesOverview(teacherPrincipal);

        assertNotNull(response);
        assertEquals(teacherUser.getUid(), response.getTeacherUid());
        assertEquals(1, response.getTotalClassroomsManaged());
        assertEquals(30L, response.getTotalStudentsManaged());
        assertEquals(8000L, response.getTotalTokensUsedByAllClasses());
        assertEquals("10A1", response.getClassrooms().get(0).getClassName());
    }

    @Test
    @DisplayName("US-SP6-06: getSchoolAdminDashboard throws ResourceNotFoundException when school does not exist")
    void getSchoolAdminDashboard_Throws_WhenSchoolNotFound() {
        UUID unknownId = UUID.randomUUID();
        when(schoolRepository.findById(unknownId)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () ->
                dashboardService.getSchoolAdminDashboard(unknownId));
    }

    @Test
    @DisplayName("US-SP6-07: getTeacherClassroomDashboard returns classroom metrics, daily token limit, and student analytics")
    void getTeacherClassroomDashboard_Success() {
        UUID classId = UUID.randomUUID();
        Classroom classroom = Classroom.builder()
                .id(classId)
                .school(school)
                .teacher(teacherUser)
                .className("10A1")
                .classCode("CVA-10A1-2026")
                .gradeLevel(10)
                .academicYear(2026)
                .status("ACTIVE")
                .dailyTokenQuota(1500)
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classId, schoolId))
                .thenReturn(Optional.of(classroom));
        when(tokenBoostRequestRepository.countByClassroom_IdAndStatus(
                classId, com.historytalk.entity.enums.TokenBoostRequestStatus.PENDING)).thenReturn(2L);
        when(classStudentRepository.findEnrolledStudentUids(classId))
                .thenReturn(List.of(studentUser.getUid()));
        when(userRepository.findAllById(List.of(studentUser.getUid())))
                .thenReturn(List.of(studentUser));
        StudentQuizSummaryProjection quizSummary = org.mockito.Mockito.mock(StudentQuizSummaryProjection.class);
        when(quizSummary.getStudentUid()).thenReturn(studentUser.getUid());
        when(quizSummary.getQuizzesAttempted()).thenReturn(5L);
        when(quizSummary.getAverageScorePercentage()).thenReturn(85.5);
        when(quizSessionRepository.findQuizSummariesByStudentUids(List.of(studentUser.getUid())))
                .thenReturn(List.of(quizSummary));

        StudentMessageCountProjection msgCount = org.mockito.Mockito.mock(StudentMessageCountProjection.class);
        when(msgCount.getStudentUid()).thenReturn(studentUser.getUid());
        when(msgCount.getMessageCount()).thenReturn(42L);
        when(messageRepository.countMessagesGroupByStudentUids(List.of(studentUser.getUid())))
                .thenReturn(List.of(msgCount));








        TeacherClassroomDashboardResponse response = dashboardService.getTeacherClassroomDashboard(classId, teacherPrincipal);

        assertNotNull(response);
        assertEquals(classId, response.getClassId());
        assertEquals("10A1", response.getClassName());
        assertEquals("CVA-10A1-2026", response.getClassCode());
        assertEquals("ACTIVE", response.getStatus());
        assertEquals(1500, response.getDailyTokenLimit());
        assertEquals(2L, response.getPendingTokenBoostRequests());
        assertEquals(1L, response.getStudentCount());
        assertEquals(42L, response.getTotalAiMessages());
        assertEquals(42.0, response.getAvgAiMessagesPerStudent());
        assertEquals(1, response.getStudents().size());

        TeacherClassroomDashboardResponse.StudentAnalyticsItem studentItem = response.getStudents().get(0);
        assertEquals(studentUser.getUid(), studentItem.getStudentId());
        assertEquals("Trần Quốc Dinh", studentItem.getFullName());
        assertEquals("HS1001", studentItem.getStudentCode());
        assertEquals(1500, studentItem.getDailyTokenLimit());
        assertEquals(500, studentItem.getDailyBonusTokens());
        assertEquals(300, studentItem.getDailyTokensUsed());
        assertEquals(1700, studentItem.getCurrentTokens());
        assertEquals(5L, studentItem.getQuizzesAttempted());
        assertEquals(85.5, studentItem.getAverageScorePercentage());
        assertEquals(42L, studentItem.getAiMessagesCount());
    }

    @Test
    @DisplayName("US-SP6-07: getTeacherClassroomDashboard throws AccessDeniedException when teacher does not own class")
    void getTeacherClassroomDashboard_Throws_WhenTeacherDoesNotOwnClass() {
        UUID classId = UUID.randomUUID();
        User otherTeacher = User.builder().uid(UUID.randomUUID()).school(school).build();
        Classroom classroom = Classroom.builder()
                .id(classId)
                .school(school)
                .teacher(otherTeacher)
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classId, schoolId))
                .thenReturn(Optional.of(classroom));

        assertThrows(AccessDeniedException.class, () ->
                dashboardService.getTeacherClassroomDashboard(classId, teacherPrincipal));
    }

    @Test
    @DisplayName("US-SP6-08: getStudentDashboard returns student daily token allowance, quiz progress, and enrolled classrooms")
    void getStudentDashboard_Success() {
        UUID studentUid = studentUser.getUid();
        when(userRepository.findById(studentUid)).thenReturn(Optional.of(studentUser));
        when(quizSessionRepository.countByUser_UidAndEndTimeIsNotNullAndDeletedAtIsNull(studentUid)).thenReturn(8L);
        when(quizSessionRepository.averageScorePercentageByUser(studentUid)).thenReturn(90.0);

        Quiz quiz = Quiz.builder().title("Chiến dịch Điện Biên Phủ").build();
        QuizSession session = QuizSession.builder()
                .sessionId(UUID.randomUUID())
                .quiz(quiz)
                .score(9.0f)
                .endTime(LocalDateTime.now(ZoneOffset.UTC))
                .build();

        when(quizSessionRepository.findRecentCompletedByUser(eq(studentUid), any(Pageable.class)))
                .thenReturn(List.of(session));

        Classroom classroom = Classroom.builder()
                .id(UUID.randomUUID())
                .className("10A1")
                .classCode("CVA-10A1-2026")
                .academicYear(2026)
                .status("ACTIVE")
                .dailyTokenQuota(1000)
                .teacher(teacherUser)
                .build();
        when(classStudentRepository.findClassroomsByStudentUid(studentUid)).thenReturn(List.of(classroom));

        StudentPersonalDashboardResponse response = dashboardService.getStudentDashboard(studentPrincipal);

        assertNotNull(response);
        assertEquals(studentUid, response.getStudentId());
        assertEquals("Trần Quốc Dinh", response.getStudentName());
        assertEquals("HS1001", response.getStudentCode());
        assertEquals("THPT Chu Văn An", response.getSchoolName());
        assertEquals(1000, response.getDailyTokenLimit());
        assertEquals(500, response.getDailyBonusTokens());
        assertEquals(1200, response.getCurrentTokens());
        assertEquals(300L, response.getTokensUsedToday());
        assertEquals(8L, response.getTotalQuizzesAttempted());
        assertEquals(90.0, response.getAverageScorePercentage());
        assertEquals(1, response.getRecentQuizzes().size());
        assertEquals("Chiến dịch Điện Biên Phủ", response.getRecentQuizzes().get(0).getQuizTitle());
        assertEquals(1, response.getEnrolledClassrooms().size());
        assertEquals("10A1", response.getEnrolledClassrooms().get(0).getClassName());
        assertEquals(2026, response.getEnrolledClassrooms().get(0).getAcademicYear());
        assertEquals("ACTIVE", response.getEnrolledClassrooms().get(0).getStatus());
        assertEquals("Nguyễn Thị Mai", response.getEnrolledClassrooms().get(0).getTeacherName());
    }

    @Test
    @DisplayName("US-SP6-09: getCustomerDashboard returns B2C active tier, era distribution, and payment history")
    void getCustomerDashboard_Success() {
        UUID userUid = customerUser.getUid();
        when(userRepository.findById(userUid)).thenReturn(Optional.of(customerUser));

        Tier tier = Tier.builder().title("PLUS").level(1).build();
        UserTier userTier = UserTier.builder()
                .tier(tier)
                .endTime(LocalDateTime.now(ZoneOffset.UTC).plusMonths(1))
                .build();
        when(userTierRepository.findCurrentActiveByUid(eq(userUid), any())).thenReturn(Optional.of(userTier));
        when(userTierRepository.findPaidChainByUid(eq(userUid), any())).thenReturn(List.of(userTier));

        when(quizSessionRepository.countByUser_UidAndEndTimeIsNotNullAndDeletedAtIsNull(userUid)).thenReturn(12L);
        when(quizSessionRepository.averageScorePercentageByUser(userUid)).thenReturn(78.4);
        when(quizSessionRepository.findRecentCompletedByUser(eq(userUid), any(Pageable.class))).thenReturn(Collections.emptyList());

        List<Object[]> eraResults = new ArrayList<>();
        eraResults.add(new Object[]{"MODERN", 7L});
        eraResults.add(new Object[]{"MEDIEVAL", 5L});
        when(quizSessionRepository.countEraDistributionByUser(userUid)).thenReturn(eraResults);

        when(messageRepository.countMessagesByUser(userUid)).thenReturn(105L);

        DashboardUserTopCharacterProjection topChar = mock(DashboardUserTopCharacterProjection.class);
        when(topChar.getCharacterId()).thenReturn(UUID.randomUUID().toString());
        when(topChar.getName()).thenReturn("Trần Hưng Đạo");
        when(topChar.getMessageCount()).thenReturn(50L);
        when(messageRepository.findTopCharactersForUser(userUid, 5)).thenReturn(List.of(topChar));

        PaymentOrder order = PaymentOrder.builder()
                .orderCode(123456L)
                .amount(99000)
                .tier(tier)
                .status(PaymentOrderStatus.PAID)
                .createdAt(LocalDateTime.now(ZoneOffset.UTC))
                .build();
        when(paymentOrderRepository.findByUser_UidOrderByCreatedAtDesc(userUid)).thenReturn(List.of(order));

        CustomerPersonalDashboardResponse response = dashboardService.getCustomerDashboard(customerPrincipal);

        assertNotNull(response);
        assertEquals(userUid, response.getUid());
        assertEquals("PLUS", response.getCurrentTier());
        assertNotNull(response.getTierExpiresAt());
        assertEquals(1500, response.getCurrentTokens());
        assertEquals(12L, response.getTotalQuizzesAttempted());
        assertEquals(78.4, response.getAverageScorePercentage());
        assertEquals(2, response.getEraDistribution().size());
        assertEquals(7L, response.getEraDistribution().get("MODERN"));
        assertEquals(105L, response.getTotalAiMessages());
        assertEquals(1, response.getTopCharacters().size());
        assertEquals("Trần Hưng Đạo", response.getTopCharacters().get(0).getCharacterName());
        assertEquals(1, response.getPaymentHistory().size());
        assertEquals(123456L, response.getPaymentHistory().get(0).getOrderCode());
        assertEquals("PAID", response.getPaymentHistory().get(0).getStatus());
    }

    @Test
    @DisplayName("P1: a free plan never expires, so the dashboard shows no expiry date even when its row's endTime passed")
    void getCustomerDashboard_freePlan_hasNoExpiry() {
        UUID userUid = customerUser.getUid();
        when(userRepository.findById(userUid)).thenReturn(Optional.of(customerUser));
        Tier free = Tier.builder().title("free").level(0).build();
        UserTier freeRow = UserTier.builder()
                .tier(free)
                .endTime(LocalDateTime.now(ZoneOffset.UTC).minusMonths(2))
                .build();
        when(userTierRepository.findCurrentActiveByUid(eq(userUid), any())).thenReturn(Optional.of(freeRow));

        CustomerPersonalDashboardResponse response = dashboardService.getCustomerDashboard(customerPrincipal);

        assertEquals("free", response.getCurrentTier());
        assertNull(response.getTierExpiresAt());
    }

    @Test
    @DisplayName("getCustomerDashboard shows the end of the whole paid chain, including queued renewals")
    void getCustomerDashboard_expiryIsEndOfPaidChain() {
        UUID userUid = customerUser.getUid();
        when(userRepository.findById(userUid)).thenReturn(Optional.of(customerUser));
        Tier plus = Tier.builder().title("PLUS").code("PLUS").level(1).build();
        LocalDateTime nov1 = LocalDateTime.of(2026, 11, 1, 0, 0);
        LocalDateTime dec1 = LocalDateTime.of(2026, 12, 1, 0, 0);
        LocalDateTime jan1 = LocalDateTime.of(2027, 1, 1, 0, 0);
        UserTier running = UserTier.builder().tier(plus).startTime(nov1).endTime(dec1).build();
        UserTier queued = UserTier.builder().tier(plus).startTime(dec1).endTime(jan1).build();
        when(userTierRepository.findCurrentActiveByUid(eq(userUid), any())).thenReturn(Optional.of(running));
        when(userTierRepository.findPaidChainByUid(eq(userUid), any())).thenReturn(List.of(running, queued));

        CustomerPersonalDashboardResponse response = dashboardService.getCustomerDashboard(customerPrincipal);

        assertEquals(jan1, response.getTierExpiresAt());
    }

    @Test
    @DisplayName("US-SP6-10: getSystemAdminDashboard returns JVM metrics, platform totals, and top wrong questions")
    void getSystemAdminDashboard_Success() {
        when(schoolRepository.sumTotalSchoolTokenQuota()).thenReturn(500000L);
        when(schoolRepository.sumUnallocatedSchoolTokenQuota()).thenReturn(270000L);
        when(messageRepository.sumTokensUsedByCustomerUsers()).thenReturn(120000L);
        when(messageRepository.sumAllTokensUsed()).thenReturn(350000L);

        DashboardTopWrongQuestionProjection wrongQ = mock(DashboardTopWrongQuestionProjection.class);
        when(wrongQ.getQuestionId()).thenReturn("q-001");
        when(wrongQ.getQuizTitle()).thenReturn("Lịch sử Việt Nam thế kỷ 10");
        when(wrongQ.getWrongAnswers()).thenReturn(45L);
        when(wrongQ.getTotalAnswers()).thenReturn(50L);
        when(wrongQ.getWrongRate()).thenReturn(0.9);

        when(quizAnswerDetailRepository.findTopWrongQuestionsForDashboard(any(), any(), eq(10)))
                .thenReturn(List.of(wrongQ));

        when(schoolRepository.count()).thenReturn(15L);
        when(schoolRepository.countByStatusAndDeletedAtIsNull(com.historytalk.entity.enums.SchoolStatus.ACTIVE)).thenReturn(13L);
        when(schoolRepository.countByStatusAndDeletedAtIsNull(com.historytalk.entity.enums.SchoolStatus.EXPIRED)).thenReturn(2L);
        when(userRepository.countAllUsers()).thenReturn(2500L);
        when(quizRepository.count()).thenReturn(80L);
        when(paymentOrderRepository.sumAmountByStatus(PaymentOrderStatus.PAID)).thenReturn(45000000L);

        SystemAdminComprehensiveDashboardResponse response = dashboardService.getSystemAdminDashboard();

        assertNotNull(response);
        assertNotNull(response.getJvmHealth());
        assertTrue(response.getJvmHealth().getTotalMemoryMb() > 0);
        assertTrue(response.getJvmHealth().getActiveThreadCount() > 0);

        assertEquals(500000L, response.getTokenSummary().getTotalTokensB2bAllocated());
        assertEquals(270000L, response.getTokenSummary().getTotalTokensB2bRemainingInPools());
        assertEquals(230000L, response.getTokenSummary().getTotalTokensB2bConsumed());
        assertEquals(120000L, response.getTokenSummary().getTotalTokensB2cConsumed());
        assertEquals(350000L, response.getTokenSummary().getTotalTokensSystemConsumed());

        assertEquals(1, response.getTopWrongQuestions().size());
        assertEquals("q-001", response.getTopWrongQuestions().get(0).getQuestionId());
        assertEquals(90.0, response.getTopWrongQuestions().get(0).getWrongRate());

        assertEquals(15L, response.getPlatformOverview().getTotalSchools());
        assertEquals(13L, response.getPlatformOverview().getActiveSchools());
        assertEquals(2L, response.getPlatformOverview().getExpiredSchools());
        assertEquals(2500L, response.getPlatformOverview().getTotalUsers());
        assertEquals(80L, response.getPlatformOverview().getTotalQuizzes());
        assertEquals(45000000L, response.getPlatformOverview().getTotalRevenue());
    }

    @Test
    @DisplayName("Sprint 10: getSchoolAdminOverview returns school-scoped users, B2B roles, local-only characters/content, and schoolTokenOverview")
    void getSchoolAdminOverview_ReturnsLocalOnlyAndSchoolTokens() {
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(userRepository.countAllUsersBySchoolId(schoolId)).thenReturn(476L);
        when(userRepository.countActiveUsersBySchoolId(schoolId)).thenReturn(475L);
        when(userRepository.countInactiveUsersBySchoolId(schoolId)).thenReturn(1L);
        when(userRepository.countDeletedUsersBySchoolId(schoolId)).thenReturn(2L);
        when(userRepository.countActiveUsersBySchoolIdAndRole(schoolId, UserRole.SCHOOL_ADMIN)).thenReturn(1L);
        when(userRepository.countBySchoolIdAndRole(schoolId, UserRole.TEACHER)).thenReturn(25L);
        when(userRepository.countBySchoolIdAndRole(schoolId, UserRole.SCHOOL_STUDENT)).thenReturn(450L);

        when(historicalContextRepository.countBySchoolIdCurrent(schoolId)).thenReturn(3L);
        when(historicalContextRepository.countBySchoolIdPublished(schoolId)).thenReturn(2L);
        when(characterRepository.countBySchoolIdCurrent(schoolId)).thenReturn(4L);
        when(characterRepository.countBySchoolIdPublished(schoolId)).thenReturn(3L);
        when(documentRepository.countBySchoolIdCurrent(schoolId)).thenReturn(6L);

        when(chatSessionRepository.countCurrentBySchoolId(schoolId)).thenReturn(40L);
        when(messageRepository.countCurrentBySchoolId(schoolId)).thenReturn(120L);

        com.historytalk.repository.dashboard.DashboardTopCharacterProjection localChar =
                mock(com.historytalk.repository.dashboard.DashboardTopCharacterProjection.class);
        when(localChar.getCharacterId()).thenReturn("char-local-1");
        when(localChar.getName()).thenReturn("Chu Văn An (Địa phương)");
        when(localChar.getTitle()).thenReturn("Vạn thế sư biểu");
        when(localChar.getTotalMessages()).thenReturn(32L);
        when(messageRepository.findTopLocalCharactersBySchoolId(schoolId, 10)).thenReturn(List.of(localChar));

        when(messageRepository.sumTokensUsedBySchoolStudents(schoolId)).thenReturn(45000L);
        when(messageRepository.sumTokensUsedBySchoolTeachers(schoolId)).thenReturn(15000L);

        DashboardOverviewResponse overview = dashboardService.getSchoolAdminOverview(schoolId);

        assertNotNull(overview);
        assertEquals(476L, overview.getUsers().getTotal());
        assertEquals(1L, overview.getRoles().getSchoolAdmins());
        assertEquals(25L, overview.getRoles().getTeachers());
        assertEquals(450L, overview.getRoles().getSchoolStudents());
        assertEquals(0L, overview.getRoles().getCustomers());

        assertEquals(3L, overview.getContent().getHistoricalContexts());
        assertEquals(4L, overview.getContent().getCharacters());
        assertEquals(6L, overview.getContent().getDocuments());

        // School Admin only has local characters, topGlobalCharacters is empty
        assertTrue(overview.getTopGlobalCharacters().isEmpty());
        assertEquals(1, overview.getTopLocalCharacters().size());
        assertEquals("Chu Văn An (Địa phương)", overview.getTopCharacters().get(0).getName());

        assertNotNull(overview.getSchoolTokenOverview());
        assertEquals(100000, overview.getSchoolTokenOverview().getTotalSchoolTokenQuota());
        assertEquals(40000, overview.getSchoolTokenOverview().getUnallocatedTokenQuota());
        assertEquals(60000, overview.getSchoolTokenOverview().getAllocatedTokens());
        assertEquals(60.0, overview.getSchoolTokenOverview().getQuotaUsagePercentage());
    }

    @Test
    @DisplayName("Sprint 10: getSchoolAdminTokenAnalytics returns school token pool management, role breakdown, and top users")
    void getSchoolAdminTokenAnalytics_ReturnsSchoolTokenManagement() {
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));

        com.historytalk.repository.dashboard.DashboardTokenSummaryProjection tokenSummary =
                mock(com.historytalk.repository.dashboard.DashboardTokenSummaryProjection.class);
        when(tokenSummary.getPromptTokens()).thenReturn(20000L);
        when(tokenSummary.getCompletionTokens()).thenReturn(40000L);
        when(tokenSummary.getTotalTokens()).thenReturn(60000L);
        when(messageRepository.sumTokensBetweenBySchoolId(any(), any(), eq(schoolId))).thenReturn(tokenSummary);

        when(messageRepository.sumTokensUsedBySchoolStudents(schoolId)).thenReturn(45000L);
        when(messageRepository.sumTokensUsedBySchoolTeachers(schoolId)).thenReturn(15000L);
        when(paymentOrderRepository.countByDeletedAtIsNullAndSchool_IdAndStatusAndOrderType(
                schoolId, PaymentOrderStatus.PAID, com.historytalk.entity.enums.PaymentOrderType.SCHOOL_TOKEN_TOPUP))
                .thenReturn(2L);
        when(paymentOrderRepository.sumTopupTokensBySchoolIdAndStatusAndOrderType(
                schoolId, PaymentOrderStatus.PAID, com.historytalk.entity.enums.PaymentOrderType.SCHOOL_TOKEN_TOPUP))
                .thenReturn(500000L);
        when(paymentOrderRepository.sumAmountBySchoolIdAndStatusAndOrderType(
                schoolId, PaymentOrderStatus.PAID, com.historytalk.entity.enums.PaymentOrderType.SCHOOL_TOKEN_TOPUP))
                .thenReturn(75000L);

        DashboardTokenUsageResponse response = dashboardService.getSchoolAdminTokenAnalytics(
                schoolId, java.time.LocalDate.of(2026, 11, 1), java.time.LocalDate.of(2026, 11, 15), "day");

        assertNotNull(response);
        assertEquals(60000L, response.getSummary().getTotalTokens());
        assertEquals(40000L, response.getSummary().getRemainingTokens());
        assertNotNull(response.getSchoolTokenManagement());
        assertEquals(100000, response.getSchoolTokenManagement().getTotalSchoolTokenQuota());
        assertEquals(2L, response.getSchoolTokenManagement().getTopupPaidOrders());
        assertEquals(500000L, response.getSchoolTokenManagement().getTopupTokensPurchased());
        assertEquals(75000L, response.getSchoolTokenManagement().getTopupAmountPaid());
        assertEquals(2, response.getTokenUsageByRole().size());
    }

    @Test
    @DisplayName("Sprint 10: getSchoolAdminTokenAnalytics accepts granularity='year' and rejects invalid granularity")
    void getSchoolAdminTokenAnalytics_SupportsYearGranularity() {
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(messageRepository.sumTokensBetweenBySchoolId(any(), any(), eq(schoolId))).thenReturn(null);
        when(messageRepository.sumTokensByPeriodBySchoolId(any(), any(), eq("year"), eq(schoolId)))
                .thenReturn(Collections.emptyList());

        DashboardTokenUsageResponse response = dashboardService.getSchoolAdminTokenAnalytics(
                schoolId, java.time.LocalDate.of(2025, 12, 1), java.time.LocalDate.of(2026, 1, 15), "year");

        assertEquals(List.of("2025-01-01", "2026-01-01"),
                response.getTrend().stream().map(DashboardTokenUsageResponse.TokenTrendPoint::getDate).toList());
        assertThrows(InvalidRequestException.class, () -> dashboardService.getSchoolAdminTokenAnalytics(
                schoolId, java.time.LocalDate.of(2026, 11, 1), java.time.LocalDate.of(2026, 11, 15), "quarter"));
    }

    @Test
    @DisplayName("getStudentDashboard clamps dailyTokensUsed to effective quota and ignores drifted message sums")
    void getStudentDashboard_ClampsUsedTodayToQuotaAndIgnoresDriftedMessageSum() {
        UUID studentUid = studentUser.getUid();
        school.setDefaultDailyStudentQuota(5000);
        studentUser.setDailyTokensUsed(8619);
        studentUser.setDailyBonusTokens(1000);
        studentUser.setLastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC));

        when(userRepository.findById(studentUid)).thenReturn(Optional.of(studentUser));
        when(classStudentRepository.findClassroomsByStudentUid(studentUid)).thenReturn(Collections.emptyList());
        when(quizSessionRepository.countByUser_UidAndEndTimeIsNotNullAndDeletedAtIsNull(studentUid)).thenReturn(0L);
        when(quizSessionRepository.averageScorePercentageByUser(studentUid)).thenReturn(0.0);
        when(quizSessionRepository.findRecentCompletedByUser(eq(studentUid), any(Pageable.class)))
                .thenReturn(Collections.emptyList());

        StudentPersonalDashboardResponse response = dashboardService.getStudentDashboard(studentPrincipal);

        assertEquals(5000, response.getDailyTokenLimit());
        assertEquals(1000, response.getDailyBonusTokens());
        assertEquals(6000L, response.getTokensUsedToday());
        assertEquals(0, response.getCurrentTokens());
        verify(messageRepository, never()).sumTokensUsedByUserSince(any(), any());
    }

    @Test
    @DisplayName("getTeacherClassroomDashboard clamps student dailyTokensUsed to effective daily limit")
    void getTeacherClassroomDashboard_ClampsStudentDailyTokensUsedToEffectiveLimit() {
        UUID classId = UUID.randomUUID();
        Classroom classroom = Classroom.builder()
                .id(classId)
                .school(school)
                .teacher(teacherUser)
                .className("10A1")
                .classCode("CVA-10A1-2026")
                .status("ACTIVE")
                .dailyTokenQuota(1500)
                .build();
        studentUser.setDailyTokensUsed(2800);
        studentUser.setDailyBonusTokens(500);
        studentUser.setLastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC));

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classId, schoolId))
                .thenReturn(Optional.of(classroom));
        when(tokenBoostRequestRepository.countByClassroom_IdAndStatus(
                classId, com.historytalk.entity.enums.TokenBoostRequestStatus.PENDING)).thenReturn(0L);
        when(classStudentRepository.findEnrolledStudentUids(classId))
                .thenReturn(List.of(studentUser.getUid()));
        when(userRepository.findAllById(List.of(studentUser.getUid())))
                .thenReturn(List.of(studentUser));
        when(quizSessionRepository.findQuizSummariesByStudentUids(List.of(studentUser.getUid())))
                .thenReturn(Collections.emptyList());
        when(messageRepository.countMessagesGroupByStudentUids(List.of(studentUser.getUid())))
                .thenReturn(Collections.emptyList());

        TeacherClassroomDashboardResponse response = dashboardService.getTeacherClassroomDashboard(classId, teacherPrincipal);

        TeacherClassroomDashboardResponse.StudentAnalyticsItem item = response.getStudents().get(0);
        assertEquals(1500, item.getDailyTokenLimit());
        assertEquals(500, item.getDailyBonusTokens());
        assertEquals(2000, item.getDailyTokensUsed());
        assertEquals(0, item.getCurrentTokens());
    }

    @Test
    @DisplayName("getClassroomStudentsTokenUsage prefers dailyTokensUsed and clamps to effective daily limit")
    void getClassroomStudentsTokenUsage_PrefersDailyTokensUsedAndClampsToEffectiveLimit() {
        Classroom classroom = Classroom.builder()
                .id(UUID.randomUUID())
                .school(school)
                .teacher(teacherUser)
                .dailyTokenQuota(2000)
                .build();
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroom.getId(), schoolId))
                .thenReturn(Optional.of(classroom));

        com.historytalk.repository.dashboard.StudentTokenUsageDetailProjection sproj =
                mock(com.historytalk.repository.dashboard.StudentTokenUsageDetailProjection.class);
        when(sproj.getStudentId()).thenReturn(UUID.randomUUID());
        when(sproj.getStudentCode()).thenReturn("HS002");
        when(sproj.getFullName()).thenReturn("Lê Văn B");
        when(sproj.getTokensUsedTotal()).thenReturn(9000L);
        when(sproj.getDailyTokensUsed()).thenReturn(2700);
        when(sproj.getDailyBonusTokens()).thenReturn(500);
        when(sproj.getMessageCount()).thenReturn(15L);

        org.springframework.data.domain.Page<com.historytalk.repository.dashboard.StudentTokenUsageDetailProjection> page =
                new org.springframework.data.domain.PageImpl<>(List.of(sproj), org.springframework.data.domain.PageRequest.of(0, 20), 1);
        when(classStudentRepository.findStudentTokenUsageInClassroom(
                eq(classroom.getId()), any(LocalDateTime.class), any(), any()))
                .thenReturn(page);

        com.historytalk.dto.PaginatedResponse<StudentTokenUsageDetailDto> response =
                dashboardService.getClassroomStudentsTokenUsage(classroom.getId(), null,
                        org.springframework.data.domain.PageRequest.of(0, 20), teacherPrincipal);

        StudentTokenUsageDetailDto dto = response.getContent().get(0);
        assertEquals(2500L, dto.getTokensUsedToday());
        assertEquals(0L, dto.getEffectiveRemainingToday());
    }

    @Test
    @DisplayName("getTeacherClassroomDashboard populates per-student assignment progress and rounded 10-point average score")
    void getTeacherClassroomDashboard_PopulatesPerStudentAssignmentStats() {
        UUID classId = UUID.randomUUID();
        UUID secondStudentId = UUID.randomUUID();
        User secondStudent = User.builder()
                .uid(secondStudentId)
                .studentCode("HS1002")
                .fullName("Nguyễn Thị Bình")
                .school(school)
                .role(UserRole.SCHOOL_STUDENT)
                .build();

        Classroom classroom = Classroom.builder()
                .id(classId)
                .school(school)
                .teacher(teacherUser)
                .className("10A1")
                .classCode("CVA-10A1-2026")
                .gradeLevel(10)
                .academicYear(2026)
                .status("ACTIVE")
                .dailyTokenQuota(1500)
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classId, schoolId))
                .thenReturn(Optional.of(classroom));
        when(classStudentRepository.findEnrolledStudentUids(classId))
                .thenReturn(List.of(studentUser.getUid(), secondStudentId));
        when(userRepository.findAllById(List.of(studentUser.getUid(), secondStudentId)))
                .thenReturn(List.of(studentUser, secondStudent));

        com.historytalk.repository.dashboard.StudentClassroomAssignmentStatsProjection assignStat =
                mock(com.historytalk.repository.dashboard.StudentClassroomAssignmentStatsProjection.class);
        when(assignStat.getStudentUid()).thenReturn(studentUser.getUid());
        when(assignStat.getTotalAssigned()).thenReturn(4L);
        when(assignStat.getSubmittedCount()).thenReturn(2L);
        when(assignStat.getLateSubmittedCount()).thenReturn(1L);
        when(assignStat.getPendingCount()).thenReturn(1L);
        when(assignStat.getOverduePendingCount()).thenReturn(1L);
        when(assignStat.getScoredCount()).thenReturn(2L);
        when(assignStat.getAvgAssignmentScore()).thenReturn(7.756);

        when(assignmentSubmissionRepository.getStudentAssignmentStatsByClassroomId(
                eq(classId), eq(List.of(studentUser.getUid(), secondStudentId)), any(LocalDateTime.class)))
                .thenReturn(List.of(assignStat));

        TeacherClassroomDashboardResponse response = dashboardService.getTeacherClassroomDashboard(classId, teacherPrincipal);

        assertEquals(2, response.getStudents().size());
        TeacherClassroomDashboardResponse.StudentAnalyticsItem first = response.getStudents().stream()
                .filter(s -> s.getStudentId().equals(studentUser.getUid()))
                .findFirst()
                .orElseThrow();
        assertEquals(4L, first.getAssignmentsAssigned());
        assertEquals(2L, first.getAssignmentsSubmitted());
        assertEquals(1L, first.getAssignmentsLate());
        assertEquals(1L, first.getAssignmentsPending());
        assertEquals(1L, first.getAssignmentsOverduePending());
        assertEquals(2L, first.getScoredAssignmentsCount());
        assertEquals(7.76, first.getAvgAssignmentScore());

        TeacherClassroomDashboardResponse.StudentAnalyticsItem second = response.getStudents().stream()
                .filter(s -> s.getStudentId().equals(secondStudentId))
                .findFirst()
                .orElseThrow();
        assertEquals(0L, second.getAssignmentsAssigned());
        assertEquals(0L, second.getAssignmentsPending());
        assertNull(second.getAvgAssignmentScore());
    }

    @Test
    @DisplayName("getTeacherClassroomDashboard populates topWrongQuestions with wrongRate scaled 0-100")
    void getTeacherClassroomDashboard_PopulatesTopWrongQuestions() {
        UUID classId = UUID.randomUUID();
        Classroom classroom = Classroom.builder()
                .id(classId)
                .school(school)
                .teacher(teacherUser)
                .className("10A1")
                .classCode("BV2HCM-10A1-2026")
                .gradeLevel(10)
                .academicYear(2026)
                .status("ACTIVE")
                .dailyTokenQuota(5000)
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classId, schoolId))
                .thenReturn(Optional.of(classroom));
        when(classStudentRepository.findEnrolledStudentUids(classId))
                .thenReturn(List.of(studentUser.getUid()));
        when(userRepository.findAllById(List.of(studentUser.getUid())))
                .thenReturn(List.of(studentUser));

        com.historytalk.repository.dashboard.DashboardTopWrongQuestionProjection wrongProj =
                mock(com.historytalk.repository.dashboard.DashboardTopWrongQuestionProjection.class);
        when(wrongProj.getQuestionId()).thenReturn("q-1");
        when(wrongProj.getQuestionContent()).thenReturn("Chiến thắng Bạch Đằng diễn ra năm nào?");
        when(wrongProj.getQuizId()).thenReturn("quiz-1");
        when(wrongProj.getQuizTitle()).thenReturn("Demo123");
        when(wrongProj.getWrongAnswers()).thenReturn(3L);
        when(wrongProj.getTotalAnswers()).thenReturn(5L);
        when(wrongProj.getWrongRate()).thenReturn(0.6);

        when(quizAnswerDetailRepository.findTopWrongQuestionsByStudentUids(List.of(studentUser.getUid()), 5))
                .thenReturn(List.of(wrongProj));

        TeacherClassroomDashboardResponse response = dashboardService.getTeacherClassroomDashboard(classId, teacherPrincipal);

        assertNotNull(response.getTopWrongQuestions());
        assertEquals(1, response.getTopWrongQuestions().size());
        TeacherClassroomDashboardResponse.WrongQuestionItem item = response.getTopWrongQuestions().get(0);
        assertEquals("q-1", item.getQuestionId());
        assertEquals("Demo123", item.getQuizTitle());
        assertEquals(3L, item.getWrongAnswers());
        assertEquals(5L, item.getTotalAnswers());
        assertEquals(60.0, item.getWrongRate());
    }

    @Test
    @DisplayName("getClassroomsTokenUsage enriches classroom learning competition metrics")
    void getClassroomsTokenUsage_EnrichesLearningCompetitionStats() {
        UUID classId = UUID.randomUUID();
        com.historytalk.repository.dashboard.ClassroomTokenUsageProjection classProj =
                mock(com.historytalk.repository.dashboard.ClassroomTokenUsageProjection.class);
        when(classProj.getClassroomId()).thenReturn(classId);
        when(classProj.getClassName()).thenReturn("10A1");
        when(classProj.getClassCode()).thenReturn("BV2HCM-10A1-2026");
        when(classProj.getGradeLevel()).thenReturn(10);
        when(classProj.getAcademicYear()).thenReturn(2026);
        when(classProj.getStatus()).thenReturn("ACTIVE");
        when(classProj.getTeacherName()).thenReturn("GV Nguyễn Thị Lan");
        when(classProj.getStudentCount()).thenReturn(30L);
        when(classProj.getTokensUsedTotal()).thenReturn(2004L);
        when(classProj.getTokensUsedToday()).thenReturn(150L);

        when(schoolRepository.existsById(schoolId)).thenReturn(true);
        when(messageRepository.sumTokensUsedBySchoolStudents(schoolId)).thenReturn(2004L);
        when(messageRepository.sumTokensUsedBySchoolTeachers(schoolId)).thenReturn(312L);
        org.springframework.data.domain.Page<com.historytalk.repository.dashboard.ClassroomTokenUsageProjection> page =
                new org.springframework.data.domain.PageImpl<>(List.of(classProj));
        when(classroomRepository.findClassroomTokenUsageList(
                eq(schoolId), any(LocalDateTime.class), isNull(), isNull(), isNull(), isNull(), any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(page);

        com.historytalk.repository.dashboard.ClassroomLearningStatsProjection learnProj =
                mock(com.historytalk.repository.dashboard.ClassroomLearningStatsProjection.class);
        when(learnProj.getClassroomId()).thenReturn(classId);
        when(learnProj.getTotalAssignments()).thenReturn(3L);
        when(learnProj.getTotalSubmissions()).thenReturn(30L);
        when(learnProj.getCompletedSubmissions()).thenReturn(21L);
        when(learnProj.getAvgAssignmentScore()).thenReturn(8.126);
        when(assignmentSubmissionRepository.getClassroomLearningStatsByClassroomIds(List.of(classId)))
                .thenReturn(List.of(learnProj));

        com.historytalk.dto.PaginatedResponse<com.historytalk.dto.dashboard.ClassroomTokenUsageSummaryDto> result =
                dashboardService.getClassroomsTokenUsage(schoolId, null, null, null, null, org.springframework.data.domain.PageRequest.of(0, 50));

        assertEquals(1, result.getContent().size());
        com.historytalk.dto.dashboard.ClassroomTokenUsageSummaryDto dto = result.getContent().get(0);
        assertEquals(3L, dto.getTotalAssignments());
        assertEquals(30L, dto.getTotalSubmissions());
        assertEquals(21L, dto.getCompletedSubmissions());
        assertEquals(70.0, dto.getAssignmentCompletionRate());
        assertEquals(8.13, dto.getAvgAssignmentScore());
    }

    @Test
    @DisplayName("getSchoolAdminDashboard populates topDiligentStudents and studentsNeedingAttention in ranked order")
    void getSchoolAdminDashboard_PopulatesDiligentAndAttentionStudents() {
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));

        UUID diligentTopId = UUID.randomUUID();
        UUID attentionTopId = UUID.randomUUID();
        UUID classId = UUID.randomUUID();

        com.historytalk.repository.dashboard.SchoolStudentCompetitionProjection diligentTop =
                mock(com.historytalk.repository.dashboard.SchoolStudentCompetitionProjection.class);
        when(diligentTop.getStudentId()).thenReturn(diligentTopId);
        when(diligentTop.getStudentCode()).thenReturn("BV001");
        when(diligentTop.getFullName()).thenReturn("Nguyễn Văn An");
        when(diligentTop.getEmail()).thenReturn("bv001@baove26.edu.vn");
        when(diligentTop.getUserName()).thenReturn("bv2-hcm_hs_bv001");
        when(diligentTop.getClassroomId()).thenReturn(classId);
        when(diligentTop.getClassName()).thenReturn("10A1");
        when(diligentTop.getTotalAssigned()).thenReturn(4L);
        when(diligentTop.getCompletedAssignments()).thenReturn(4L);
        when(diligentTop.getOnTimeAssignments()).thenReturn(4L);
        when(diligentTop.getLateAssignments()).thenReturn(0L);
        when(diligentTop.getOverduePendingAssignments()).thenReturn(0L);
        when(diligentTop.getAvgAssignmentScore()).thenReturn(9.25);
        when(diligentTop.getAiMessagesCount()).thenReturn(20L);
        when(diligentTop.getTokensUsedTotal()).thenReturn(800L);

        com.historytalk.repository.dashboard.SchoolStudentCompetitionProjection attentionTop =
                mock(com.historytalk.repository.dashboard.SchoolStudentCompetitionProjection.class);
        when(attentionTop.getStudentId()).thenReturn(attentionTopId);
        when(attentionTop.getStudentCode()).thenReturn("BV009");
        when(attentionTop.getFullName()).thenReturn("Đỗ Văn Bình");
        when(attentionTop.getClassName()).thenReturn("10A1");
        when(attentionTop.getTotalAssigned()).thenReturn(4L);
        when(attentionTop.getCompletedAssignments()).thenReturn(1L);
        when(attentionTop.getOnTimeAssignments()).thenReturn(0L);
        when(attentionTop.getLateAssignments()).thenReturn(1L);
        when(attentionTop.getOverduePendingAssignments()).thenReturn(3L);
        when(attentionTop.getAvgAssignmentScore()).thenReturn(3.5);
        when(attentionTop.getAiMessagesCount()).thenReturn(2L);
        when(attentionTop.getTokensUsedTotal()).thenReturn(50L);

        when(assignmentSubmissionRepository.getSchoolStudentCompetitionStats(eq(schoolId), any(LocalDateTime.class)))
                .thenReturn(List.of(attentionTop, diligentTop));

        SchoolAdminDashboardResponse response = dashboardService.getSchoolAdminDashboard(schoolId);

        assertEquals(2, response.getTopDiligentStudents().size());
        assertEquals("BV001", response.getTopDiligentStudents().get(0).getStudentCode());
        assertEquals("bv001@baove26.edu.vn", response.getTopDiligentStudents().get(0).getEmail());
        assertEquals(classId, response.getTopDiligentStudents().get(0).getClassroomId());
        assertEquals(9.25, response.getTopDiligentStudents().get(0).getAvgAssignmentScore());

        assertEquals(1, response.getStudentsNeedingAttention().size());
        assertEquals("BV009", response.getStudentsNeedingAttention().get(0).getStudentCode());
        assertEquals(1L, response.getStudentsNeedingAttention().get(0).getLateAssignments());
        assertEquals(3L, response.getStudentsNeedingAttention().get(0).getOverduePendingAssignments());
    }
}
