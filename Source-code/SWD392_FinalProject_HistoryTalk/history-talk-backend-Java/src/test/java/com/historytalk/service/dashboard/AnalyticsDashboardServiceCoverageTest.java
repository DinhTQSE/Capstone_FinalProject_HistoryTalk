package com.historytalk.service.dashboard;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.dashboard.ClassroomTokenUsageSummaryDto;
import com.historytalk.dto.dashboard.CustomerPersonalDashboardResponse;
import com.historytalk.dto.dashboard.DashboardChatActivityResponse;
import com.historytalk.dto.dashboard.DashboardContentSummaryResponse;
import com.historytalk.dto.dashboard.DashboardQuizAnalyticsResponse;
import com.historytalk.dto.dashboard.DashboardTokenUsageResponse;
import com.historytalk.dto.dashboard.DashboardUserAnalyticsResponse;
import com.historytalk.dto.dashboard.SchoolAdminDashboardResponse;
import com.historytalk.dto.dashboard.StudentPersonalDashboardResponse;
import com.historytalk.dto.dashboard.StudentTokenUsageDetailDto;
import com.historytalk.dto.dashboard.TeacherClassesOverviewResponse;
import com.historytalk.dto.dashboard.TeacherClassroomDashboardResponse;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.EnterprisePackage;
import com.historytalk.entity.enums.SchoolStatus;
import com.historytalk.entity.enums.TokenBoostRequestStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.quiz.Question;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.entity.quiz.QuizSession;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.exception.UnauthorizedException;
import com.historytalk.repository.CharacterRepository;
import com.historytalk.repository.ChatSessionRepository;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.MessageRepository;
import com.historytalk.repository.QuestionRepository;
import com.historytalk.repository.QuizAnswerDetailRepository;
import com.historytalk.repository.QuizRepository;
import com.historytalk.repository.QuizSessionRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
import com.historytalk.repository.dashboard.AssignmentSubmissionStatsProjection;
import com.historytalk.repository.dashboard.ClassroomLearningStatsProjection;
import com.historytalk.repository.dashboard.ClassroomTokenUsageProjection;
import com.historytalk.repository.dashboard.DashboardPeriodCountProjection;
import com.historytalk.repository.dashboard.DashboardQuizTrendProjection;
import com.historytalk.repository.dashboard.DashboardTokenBalanceSummaryProjection;
import com.historytalk.repository.dashboard.DashboardTokenSummaryProjection;
import com.historytalk.repository.dashboard.DashboardTokenTrendProjection;
import com.historytalk.repository.dashboard.DashboardTopQuizProjection;
import com.historytalk.repository.dashboard.DashboardTopTokenUserProjection;
import com.historytalk.repository.dashboard.DashboardTopWrongQuestionProjection;
import com.historytalk.repository.dashboard.SchoolStudentCompetitionProjection;
import com.historytalk.repository.dashboard.StudentQuizSummaryProjection;
import com.historytalk.repository.dashboard.StudentTokenUsageDetailProjection;
import com.historytalk.repository.payment.PaymentOrderRepository;
import com.historytalk.repository.payment.UserTierRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.repository.school.TokenBoostRequestRepository;
import com.historytalk.security.AuthenticatedPrincipal;
import com.historytalk.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AnalyticsDashboardServiceCoverageTest {

    @Mock private SchoolRepository schoolRepository;
    @Mock private ClassroomRepository classroomRepository;
    @Mock private ClassStudentRepository classStudentRepository;
    @Mock private UserRepository userRepository;
    @Mock private HistoricalContextRepository historicalContextRepository;
    @Mock private CharacterRepository characterRepository;
    @Mock private DocumentRepository documentRepository;
    @Mock private ChatSessionRepository chatSessionRepository;
    @Mock private QuizRepository quizRepository;
    @Mock private QuestionRepository questionRepository;
    @Mock private QuizSessionRepository quizSessionRepository;
    @Mock private QuizAnswerDetailRepository quizAnswerDetailRepository;
    @Mock private MessageRepository messageRepository;
    @Mock private PaymentOrderRepository paymentOrderRepository;
    @Mock private UserTierRepository userTierRepository;
    @Mock private TokenBoostRequestRepository tokenBoostRequestRepository;
    @Mock private AssignmentSubmissionRepository assignmentSubmissionRepository;

    @InjectMocks
    private AnalyticsDashboardServiceImpl dashboardService;

    private UUID schoolId;
    private School school;
    private User schoolAdminUser;
    private User teacherUser;
    private User studentUser;

    @BeforeEach
    void setUp() {
        schoolId = UUID.randomUUID();
        school = School.builder()
                .id(schoolId)
                .name("THPT Lê Hồng Phong")
                .schoolCode("LHP")
                .packageType(EnterprisePackage.ENTERPRISE_MEDIUM)
                .status(SchoolStatus.ACTIVE)
                .totalSchoolTokenQuota(200_000)
                .unallocatedTokenQuota(50_000)
                .defaultDailyStudentQuota(2000)
                .defaultDailyTeacherQuota(5000)
                .build();

        schoolAdminUser = User.builder()
                .uid(UUID.randomUUID())
                .userName("lhp_admin")
                .fullName("Admin LHP")
                .role(UserRole.SCHOOL_ADMIN)
                .school(school)
                .build();

        teacherUser = User.builder()
                .uid(UUID.randomUUID())
                .userName("lhp_gv")
                .fullName("GV Minh")
                .role(UserRole.TEACHER)
                .school(school)
                .build();

        studentUser = User.builder()
                .uid(UUID.randomUUID())
                .userName("lhp_hs")
                .fullName("HS Nam")
                .studentCode("HS01")
                .role(UserRole.SCHOOL_STUDENT)
                .school(school)
                .build();
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    // ==================== getSchoolAdminUserAnalytics ====================

    @Test
    void getSchoolAdminUserAnalytics_dayGranularity_mapsSummaryRolesAndTrend() {
        LocalDate from = LocalDate.of(2026, 10, 1);
        LocalDate to = LocalDate.of(2026, 10, 3);
        when(schoolRepository.existsById(schoolId)).thenReturn(true);

        DashboardPeriodCountProjection newP = mock(DashboardPeriodCountProjection.class);
        when(newP.getPeriod()).thenReturn("2026-10-01");
        when(newP.getCount()).thenReturn(4L);
        DashboardPeriodCountProjection activeP = mock(DashboardPeriodCountProjection.class);
        when(activeP.getPeriod()).thenReturn("2026-10-02");
        when(activeP.getCount()).thenReturn(null);

        when(userRepository.countNewUsersByPeriodAndSchoolId(any(), any(), eq("day"), eq(schoolId)))
                .thenReturn(List.of(newP));
        when(userRepository.countActiveUsersByPeriodAndSchoolId(any(), any(), eq("day"), eq(schoolId)))
                .thenReturn(List.of(activeP));
        when(userRepository.countAllUsersBySchoolId(schoolId)).thenReturn(100L);
        when(userRepository.countActiveUsersBySchoolId(schoolId)).thenReturn(90L);
        when(userRepository.countInactiveUsersBySchoolId(schoolId)).thenReturn(5L);
        when(userRepository.countDeletedUsersBySchoolId(schoolId)).thenReturn(5L);
        when(userRepository.countRecentlyActiveUsersBySchoolId(eq(schoolId), any())).thenReturn(40L);
        when(userRepository.countActiveUsersBySchoolIdAndRole(schoolId, UserRole.SCHOOL_ADMIN)).thenReturn(1L);
        when(userRepository.countActiveUsersBySchoolIdAndRole(schoolId, UserRole.TEACHER)).thenReturn(9L);
        when(userRepository.countActiveUsersBySchoolIdAndRole(schoolId, UserRole.SCHOOL_STUDENT)).thenReturn(80L);

        DashboardUserAnalyticsResponse resp = dashboardService.getSchoolAdminUserAnalytics(schoolId, from, to, null);

        assertThat(resp.getSummary().getTotal()).isEqualTo(100L);
        assertThat(resp.getSummary().getRecentlyActive()).isEqualTo(40L);
        assertThat(resp.getByRole()).hasSize(3);
        assertThat(resp.getTrend()).hasSize(3);
        assertThat(resp.getTrend().get(0).getNewUsers()).isEqualTo(4L);
        assertThat(resp.getTrend().get(1).getActiveUsers()).isEqualTo(0L);
    }

    @Test
    void getSchoolAdminUserAnalytics_invalidDateRangesAndMissingSchool_throw() {
        LocalDate d1 = LocalDate.of(2026, 10, 10);
        LocalDate d2 = LocalDate.of(2026, 10, 1);

        // from > to
        assertThatThrownBy(() -> dashboardService.getSchoolAdminUserAnalytics(schoolId, d1, d2, "day"))
                .isInstanceOf(InvalidRequestException.class);

        // range > 180 days
        assertThatThrownBy(() -> dashboardService.getSchoolAdminUserAnalytics(
                schoolId, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 10, 1), "day"))
                .isInstanceOf(InvalidRequestException.class);

        // school not found
        when(schoolRepository.existsById(schoolId)).thenReturn(false);
        assertThatThrownBy(() -> dashboardService.getSchoolAdminUserAnalytics(schoolId, null, null, "day"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ==================== getSchoolAdminContentSummary ====================

    @Test
    void getSchoolAdminContentSummary_returnsLocalInventoryAndValidatesSchool() {
        when(schoolRepository.existsById(schoolId)).thenReturn(true);
        when(historicalContextRepository.countBySchoolIdCurrent(schoolId)).thenReturn(5L);
        when(historicalContextRepository.countBySchoolIdPublished(schoolId)).thenReturn(4L);
        when(historicalContextRepository.countBySchoolIdActive(schoolId)).thenReturn(3L);
        when(characterRepository.countBySchoolIdCurrent(schoolId)).thenReturn(8L);
        when(characterRepository.countBySchoolIdPublished(schoolId)).thenReturn(6L);
        when(characterRepository.countBySchoolIdActive(schoolId)).thenReturn(5L);
        when(documentRepository.countBySchoolIdCurrent(schoolId)).thenReturn(10L);
        when(documentRepository.countBySchoolIdActive(schoolId)).thenReturn(9L);

        DashboardContentSummaryResponse resp = dashboardService.getSchoolAdminContentSummary(schoolId);

        assertThat(resp.getHistoricalContexts().getTotal()).isEqualTo(5L);
        assertThat(resp.getCharacters().getPublished()).isEqualTo(6L);
        assertThat(resp.getDocuments().getActive()).isEqualTo(9L);

        when(schoolRepository.existsById(schoolId)).thenReturn(false);
        assertThatThrownBy(() -> dashboardService.getSchoolAdminContentSummary(schoolId))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ==================== getSchoolAdminChatActivity ====================

    @Test
    void getSchoolAdminChatActivity_weekGranularity_returnsSummaryAndTrend() {
        LocalDate from = LocalDate.of(2026, 10, 5); // Monday
        LocalDate to = LocalDate.of(2026, 10, 18); // Sunday next week
        when(schoolRepository.existsById(schoolId)).thenReturn(true);

        DashboardPeriodCountProjection sessP = mock(DashboardPeriodCountProjection.class);
        when(sessP.getPeriod()).thenReturn("2026-10-05");
        when(sessP.getCount()).thenReturn(12L);
        DashboardPeriodCountProjection msgP = mock(DashboardPeriodCountProjection.class);
        when(msgP.getPeriod()).thenReturn("2026-10-12");
        when(msgP.getCount()).thenReturn(80L);

        when(chatSessionRepository.countSessionsByPeriodAndSchoolId(any(), any(), eq("week"), eq(schoolId)))
                .thenReturn(List.of(sessP));
        when(messageRepository.countMessagesByPeriodAndSchoolId(any(), any(), eq("week"), eq(schoolId)))
                .thenReturn(List.of(msgP));
        when(chatSessionRepository.countCurrentBySchoolId(schoolId)).thenReturn(30L);
        when(chatSessionRepository.countActiveSinceBySchoolId(any(), eq(schoolId))).thenReturn(2L);
        when(messageRepository.countCurrentBySchoolId(schoolId)).thenReturn(200L);
        when(messageRepository.countByAiFlagAndSchoolId(false, schoolId)).thenReturn(100L);
        when(messageRepository.countByAiFlagAndSchoolId(true, schoolId)).thenReturn(100L);
        when(chatSessionRepository.countCreatedBetweenBySchoolId(any(), any(), eq(schoolId))).thenReturn(4L);
        when(messageRepository.countCreatedBetweenBySchoolId(any(), any(), eq(schoolId))).thenReturn(25L);

        DashboardChatActivityResponse resp = dashboardService.getSchoolAdminChatActivity(schoolId, from, to, "week");

        assertThat(resp.getSummary().getSessions()).isEqualTo(30L);
        assertThat(resp.getSummary().getActiveSessions()).isEqualTo(2L);
        assertThat(resp.getSummary().getMessagesToday()).isEqualTo(25L);
        assertThat(resp.getTrend()).hasSize(2);
        assertThat(resp.getTrend().get(0).getSessions()).isEqualTo(12L);
        assertThat(resp.getTrend().get(1).getMessages()).isEqualTo(80L);
    }

    // ==================== getSchoolAdminQuizAnalytics ====================

    @Test
    void getSchoolAdminQuizAnalytics_monthGranularity_mapsSummaryTrendTopQuizzesAndWrongQuestions() {
        LocalDate from = LocalDate.of(2026, 9, 1);
        LocalDate to = LocalDate.of(2026, 10, 15);
        when(schoolRepository.existsById(schoolId)).thenReturn(true);

        when(quizRepository.countBySchoolIdAllQuizzes(schoolId)).thenReturn(10L);
        when(quizRepository.countBySchoolIdPublishedQuizzes(schoolId)).thenReturn(7L);
        when(quizRepository.countBySchoolIdDraftQuizzes(schoolId)).thenReturn(2L);
        when(quizRepository.countBySchoolIdDeletedQuizzes(schoolId)).thenReturn(1L);
        when(quizSessionRepository.countStartedSessionsBySchoolId(schoolId)).thenReturn(50L);
        when(quizSessionRepository.countCompletedSessionsBySchoolId(schoolId)).thenReturn(40L);
        when(quizSessionRepository.averageScorePercentageBySchoolId(schoolId)).thenReturn(82.5);

        DashboardQuizTrendProjection qTrend = mock(DashboardQuizTrendProjection.class);
        when(qTrend.getPeriod()).thenReturn("2026-09-01");
        when(qTrend.getStarted()).thenReturn(20L);
        when(qTrend.getCompleted()).thenReturn(16L);
        when(quizSessionRepository.countSessionsByPeriodAndSchoolId(any(), any(), eq("month"), eq(schoolId)))
                .thenReturn(List.of(qTrend));

        DashboardTopQuizProjection topQuiz = mock(DashboardTopQuizProjection.class);
        when(topQuiz.getQuizId()).thenReturn("quiz-1");
        when(topQuiz.getTitle()).thenReturn("Bạch Đằng");
        when(topQuiz.getLevel()).thenReturn("MEDIUM");
        when(topQuiz.getStartedSessions()).thenReturn(15L);
        when(topQuiz.getCompletedSessions()).thenReturn(12L);
        when(topQuiz.getAverageScorePercentage()).thenReturn(88.0);
        when(quizRepository.findTopQuizzesForDashboardBySchoolId(any(), any(), eq(schoolId), eq(5)))
                .thenReturn(List.of(topQuiz));

        DashboardTopWrongQuestionProjection wrongQ = mock(DashboardTopWrongQuestionProjection.class);
        when(wrongQ.getQuestionId()).thenReturn("q-1");
        when(wrongQ.getQuestionContent()).thenReturn("Năm nào?");
        when(wrongQ.getQuizId()).thenReturn("quiz-1");
        when(wrongQ.getQuizTitle()).thenReturn("Bạch Đằng");
        when(wrongQ.getWrongAnswers()).thenReturn(8L);
        when(wrongQ.getTotalAnswers()).thenReturn(10L);
        when(wrongQ.getWrongRate()).thenReturn(0.8);
        when(quizAnswerDetailRepository.findTopWrongQuestionsForDashboardBySchoolId(any(), any(), eq(schoolId), eq(5)))
                .thenReturn(List.of(wrongQ));

        DashboardQuizAnalyticsResponse resp = dashboardService.getSchoolAdminQuizAnalytics(schoolId, from, to, "month");

        assertThat(resp.getSummary().getTotalQuizzes()).isEqualTo(10L);
        assertThat(resp.getSummary().getCompletionRate()).isEqualTo(80.0);
        assertThat(resp.getSessionsTrend()).hasSize(2);
        assertThat(resp.getSessionsTrend().get(0).getStarted()).isEqualTo(20L);
        assertThat(resp.getSessionsTrend().get(1).getCompleted()).isEqualTo(0L);
        assertThat(resp.getTopQuizzes()).hasSize(1);
        assertThat(resp.getTopQuizzes().get(0).getTitle()).isEqualTo("Bạch Đằng");
        assertThat(resp.getTopWrongQuestions()).hasSize(1);
        assertThat(resp.getTopWrongQuestions().get(0).getWrongRate()).isEqualTo(80.0);
    }

    // ==================== getSchoolAdminTokenAnalytics (full projections) ====================

    @Test
    void getSchoolAdminTokenAnalytics_populatesBalanceTrendTopUsersRoleUsageAndTopClassrooms() {
        LocalDate from = LocalDate.of(2026, 10, 1);
        LocalDate to = LocalDate.of(2026, 10, 2);
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));

        DashboardTokenSummaryProjection totalSum = mock(DashboardTokenSummaryProjection.class);
        when(totalSum.getPromptTokens()).thenReturn(3000L);
        when(totalSum.getCompletionTokens()).thenReturn(7000L);
        when(totalSum.getTotalTokens()).thenReturn(10000L);
        when(messageRepository.sumTokensBetweenBySchoolId(any(), any(), eq(schoolId))).thenReturn(totalSum);

        DashboardTokenBalanceSummaryProjection bal = mock(DashboardTokenBalanceSummaryProjection.class);
        when(bal.getAverageRemainingTokens()).thenReturn(1250.5);
        when(bal.getUsersOutOfTokens()).thenReturn(3L);
        when(userRepository.getTokenBalanceSummaryBySchoolId(schoolId)).thenReturn(bal);

        DashboardTokenTrendProjection tRow = mock(DashboardTokenTrendProjection.class);
        when(tRow.getPeriod()).thenReturn("2026-10-01");
        when(tRow.getPromptTokens()).thenReturn(1000L);
        when(tRow.getCompletionTokens()).thenReturn(2000L);
        when(tRow.getTotalTokens()).thenReturn(3000L);
        when(messageRepository.sumTokensByPeriodBySchoolId(any(), any(), eq("day"), eq(schoolId)))
                .thenReturn(List.of(tRow));

        DashboardTopTokenUserProjection topUser = mock(DashboardTopTokenUserProjection.class);
        when(topUser.getUid()).thenReturn(studentUser.getUid().toString());
        when(topUser.getUserName()).thenReturn("lhp_hs");
        when(topUser.getEmail()).thenReturn("hs@lhp.edu");
        when(topUser.getTotalTokens()).thenReturn(4500L);
        when(messageRepository.findTopTokenUsersBySchoolId(any(), any(), eq(schoolId), eq(10)))
                .thenReturn(List.of(topUser));

        DashboardTokenSummaryProjection stuSum = mock(DashboardTokenSummaryProjection.class);
        when(stuSum.getPromptTokens()).thenReturn(2000L);
        when(stuSum.getCompletionTokens()).thenReturn(6000L);
        when(stuSum.getTotalTokens()).thenReturn(8000L);
        DashboardTokenSummaryProjection teaSum = mock(DashboardTokenSummaryProjection.class);
        when(teaSum.getPromptTokens()).thenReturn(1000L);
        when(teaSum.getCompletionTokens()).thenReturn(1000L);
        when(teaSum.getTotalTokens()).thenReturn(2000L);
        when(messageRepository.sumTokensBetweenBySchoolIdAndRole(any(), any(), eq(schoolId), eq("SCHOOL_STUDENT")))
                .thenReturn(stuSum);
        when(messageRepository.sumTokensBetweenBySchoolIdAndRole(any(), any(), eq(schoolId), eq("TEACHER")))
                .thenReturn(teaSum);

        ClassroomTokenUsageProjection topClass = mock(ClassroomTokenUsageProjection.class);
        when(topClass.getClassroomId()).thenReturn(UUID.randomUUID());
        when(topClass.getClassName()).thenReturn("12A1");
        when(topClass.getTokensUsedTotal()).thenReturn(5000L);
        when(topClass.getTokensUsedToday()).thenReturn(400L);
        when(topClass.getStudentCount()).thenReturn(35L);
        when(classroomRepository.findTopClassroomsByTokenUsage(eq(schoolId), any(), eq(5)))
                .thenReturn(List.of(topClass));
        when(messageRepository.sumTokensUsedBySchoolStudents(schoolId)).thenReturn(8000L);
        when(messageRepository.sumTokensUsedBySchoolTeachers(schoolId)).thenReturn(2000L);

        DashboardTokenUsageResponse resp = dashboardService.getSchoolAdminTokenAnalytics(schoolId, from, to, "day");

        assertThat(resp.getSummary().getAverageRemainingTokens()).isEqualTo(1250.5);
        assertThat(resp.getSummary().getUsersOutOfTokens()).isEqualTo(3L);
        assertThat(resp.getTrend()).hasSize(2);
        assertThat(resp.getTrend().get(0).getTotalTokens()).isEqualTo(3000L);
        assertThat(resp.getTopUsersByTokenUsage()).hasSize(1);
        assertThat(resp.getTopClassroomsByTokenUsage()).hasSize(1);
        assertThat(resp.getTopClassroomsByTokenUsage().get(0).getPercentageOfSchoolUsage()).isEqualTo(50.0);
        assertThat(resp.getTokenUsageByRole().get(0).getUsagePercentage()).isEqualTo(80.0);
        assertThat(resp.getTokenUsageByRole().get(1).getUsagePercentage()).isEqualTo(20.0);
    }

    // ==================== getSchoolAdminDashboard: topClassrooms, competition + quiz summaries, auth errors ====================

    @Test
    void getSchoolAdminDashboard_enrichesTopClassroomsAndStudentQuizSummaries() {
        UUID classId = UUID.randomUUID();
        UUID stu1Id = UUID.randomUUID();
        UUID stu2Id = UUID.randomUUID();

        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(messageRepository.sumTokensUsedBySchoolStudents(schoolId)).thenReturn(1000L);
        when(messageRepository.sumTokensUsedBySchoolTeachers(schoolId)).thenReturn(1000L);

        ClassroomTokenUsageProjection cProj = mock(ClassroomTokenUsageProjection.class);
        when(cProj.getClassroomId()).thenReturn(classId);
        when(cProj.getClassName()).thenReturn("11A1");
        when(cProj.getTokensUsedTotal()).thenReturn(1000L);
        when(classroomRepository.findTopClassroomsByTokenUsage(eq(schoolId), any(), eq(5)))
                .thenReturn(List.of(cProj));

        ClassroomLearningStatsProjection learnProj = mock(ClassroomLearningStatsProjection.class);
        when(learnProj.getClassroomId()).thenReturn(classId);
        when(learnProj.getTotalAssignments()).thenReturn(2L);
        when(learnProj.getTotalSubmissions()).thenReturn(10L);
        when(learnProj.getCompletedSubmissions()).thenReturn(8L);
        when(learnProj.getAvgAssignmentScore()).thenReturn(8.5);
        when(assignmentSubmissionRepository.getClassroomLearningStatsByClassroomIds(List.of(classId)))
                .thenReturn(List.of(learnProj));

        SchoolStudentCompetitionProjection s1 = mock(SchoolStudentCompetitionProjection.class);
        when(s1.getStudentId()).thenReturn(stu1Id);
        when(s1.getFullName()).thenReturn("HS A");
        when(s1.getTotalAssigned()).thenReturn(3L);
        when(s1.getCompletedAssignments()).thenReturn(3L);
        when(s1.getOnTimeAssignments()).thenReturn(3L);
        when(s1.getAvgAssignmentScore()).thenReturn(9.0);
        when(s1.getAiMessagesCount()).thenReturn(10L);

        SchoolStudentCompetitionProjection s2 = mock(SchoolStudentCompetitionProjection.class);
        when(s2.getStudentId()).thenReturn(stu2Id);
        when(s2.getFullName()).thenReturn("HS B");
        when(s2.getTotalAssigned()).thenReturn(3L);
        when(s2.getCompletedAssignments()).thenReturn(0L);
        when(s2.getOverduePendingAssignments()).thenReturn(0L);
        when(s2.getAvgAssignmentScore()).thenReturn(null);
        when(s2.getAiMessagesCount()).thenReturn(1L);

        when(assignmentSubmissionRepository.getSchoolStudentCompetitionStats(eq(schoolId), any()))
                .thenReturn(List.of(s1, s2));

        StudentQuizSummaryProjection qSum = mock(StudentQuizSummaryProjection.class);
        when(qSum.getStudentUid()).thenReturn(stu1Id);
        when(qSum.getQuizzesAttempted()).thenReturn(4L);
        when(qSum.getAverageScorePercentage()).thenReturn(85.0);
        when(quizSessionRepository.findQuizSummariesByStudentUids(List.of(stu1Id, stu2Id)))
                .thenReturn(List.of(qSum));

        SchoolAdminDashboardResponse resp = dashboardService.getSchoolAdminDashboard(schoolId);

        assertThat(resp.getTopClassroomsByTokenUsage()).hasSize(1);
        assertThat(resp.getTopClassroomsByTokenUsage().get(0).getAssignmentCompletionRate()).isEqualTo(80.0);
        assertThat(resp.getTopDiligentStudents()).hasSize(2);
        assertThat(resp.getTopDiligentStudents().get(0).getAvgQuizScore()).isEqualTo(8.5);
        assertThat(resp.getStudentsNeedingAttention()).hasSize(1);
        assertThat(resp.getStudentsNeedingAttention().get(0).getStudentId()).isEqualTo(stu2Id);
    }

    @Test
    void resolveSchoolIdOrThrow_unauthenticatedOrNoSchool_throws() {
        // No auth in SecurityContext -> UnauthorizedException
        assertThatThrownBy(() -> dashboardService.getSchoolAdminDashboard(null))
                .isInstanceOf(UnauthorizedException.class);

        // Auth user with no school -> InvalidRequestException
        User orphanAdmin = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_ADMIN).school(null).build();
        setAuthPrincipal(orphanAdmin.getUid(), "SCHOOL_ADMIN");
        when(userRepository.findById(orphanAdmin.getUid())).thenReturn(Optional.of(orphanAdmin));
        assertThatThrownBy(() -> dashboardService.getSchoolAdminDashboard(null))
                .isInstanceOf(InvalidRequestException.class);
    }

    // ==================== Student, Customer, Teacher edge cases ====================

    @Test
    void getStudentDashboard_nullLastTokenResetAndBatchQuestionCounts() {
        UUID stuUid = studentUser.getUid();
        studentUser.setLastTokenResetAt(null);
        studentUser.setDailyTokensUsed(null);

        UUID quiz1Id = UUID.randomUUID();
        UUID quiz2Id = UUID.randomUUID();
        Quiz quiz1 = Quiz.builder().quizId(quiz1Id).title("Q1").build();
        Quiz quiz2 = Quiz.builder().quizId(quiz2Id).title("Q2").questions(List.of(new Question(), new Question())).build();

        QuizSession sess1 = QuizSession.builder().sessionId(UUID.randomUUID()).quiz(quiz1).score(3.0f)
                .endTime(LocalDateTime.now(ZoneOffset.UTC)).build();
        QuizSession sess2 = QuizSession.builder().sessionId(UUID.randomUUID()).quiz(quiz2).score(1.0f)
                .endTime(LocalDateTime.now(ZoneOffset.UTC)).build();
        QuizSession sessNullScore = QuizSession.builder().sessionId(UUID.randomUUID()).quiz(quiz1).score(null)
                .endTime(LocalDateTime.now(ZoneOffset.UTC)).build();

        when(userRepository.findById(stuUid)).thenReturn(Optional.of(studentUser));
        when(classStudentRepository.findClassroomsByStudentUid(stuUid)).thenReturn(List.of());
        when(messageRepository.sumTokensUsedByUserSince(eq(stuUid), any())).thenReturn(400L);
        when(quizSessionRepository.findRecentCompletedByUser(eq(stuUid), any(Pageable.class)))
                .thenReturn(List.of(sess1, sess2, sessNullScore));
        when(questionRepository.countActiveByQuizIds(List.of(quiz1Id, quiz2Id)))
                .thenReturn(List.<Object[]>of(new Object[]{quiz1Id, 4L}));

        StudentPersonalDashboardResponse resp = dashboardService.getStudentDashboard(new UserPrincipal(studentUser));

        assertThat(resp.getTokensUsedToday()).isEqualTo(400L);
        assertThat(resp.getRecentQuizzes()).hasSize(3);
        assertThat(resp.getRecentQuizzes().get(0).getPercentage()).isEqualTo(75.0);
        assertThat(resp.getRecentQuizzes().get(1).getPercentage()).isEqualTo(50.0);
        assertThat(resp.getRecentQuizzes().get(2).getPercentage()).isEqualTo(0.0);

        // Missing student -> ResourceNotFoundException
        when(userRepository.findById(stuUid)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> dashboardService.getStudentDashboard(new UserPrincipal(studentUser)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getCustomerDashboard_resolvesNullPrincipalAndHandlesUnknownEra() {
        User customer = User.builder().uid(UUID.randomUUID()).userName("cust").role(UserRole.CUSTOMER).token(100).build();
        setAuthPrincipal(customer.getUid(), "CUSTOMER");
        when(userRepository.findById(customer.getUid())).thenReturn(Optional.of(customer));
        when(userTierRepository.findCurrentActiveByUid(eq(customer.getUid()), any())).thenReturn(Optional.empty());
        when(userTierRepository.findPaidChainByUid(eq(customer.getUid()), any())).thenReturn(List.of());
        when(quizSessionRepository.findRecentCompletedByUser(eq(customer.getUid()), any(Pageable.class))).thenReturn(List.of());

        List<Object[]> eras = new ArrayList<>();
        eras.add(new Object[]{null, "not-a-number"});
        when(quizSessionRepository.countEraDistributionByUser(customer.getUid())).thenReturn(eras);
        when(messageRepository.findTopCharactersForUser(customer.getUid(), 5)).thenReturn(List.of());
        when(paymentOrderRepository.findByUser_UidOrderByCreatedAtDesc(customer.getUid())).thenReturn(List.of());

        CustomerPersonalDashboardResponse resp = dashboardService.getCustomerDashboard(null);

        assertThat(resp.getCurrentTier()).isEqualTo("FREE");
        assertThat(resp.getEraDistribution()).containsEntry("UNKNOWN", 0L);
    }

    @Test
    void getTeacherClassroomDashboard_emptyClassWithAssignmentStatsAndNotFound() {
        UUID classId = UUID.randomUUID();
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classId, schoolId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> dashboardService.getTeacherClassroomDashboard(classId, new UserPrincipal(teacherUser)))
                .isInstanceOf(ResourceNotFoundException.class);

        Classroom classroom = Classroom.builder().id(classId).school(school).teacher(teacherUser).className("10A2").build();
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classId, schoolId)).thenReturn(Optional.of(classroom));
        when(classStudentRepository.findEnrolledStudentUids(classId)).thenReturn(List.of());
        when(tokenBoostRequestRepository.countByClassroom_IdAndStatus(classId, TokenBoostRequestStatus.PENDING)).thenReturn(1L);

        AssignmentSubmissionStatsProjection stats = mock(AssignmentSubmissionStatsProjection.class);
        when(stats.getTotalSubmissions()).thenReturn(20L);
        when(stats.getSubmittedCount()).thenReturn(10L);
        when(stats.getLateSubmittedCount()).thenReturn(5L);
        when(stats.getNotStartedCount()).thenReturn(3L);
        when(stats.getInProgressCount()).thenReturn(2L);
        when(assignmentSubmissionRepository.getSubmissionStatsByClassroomId(classId)).thenReturn(stats);

        TeacherClassroomDashboardResponse resp = dashboardService.getTeacherClassroomDashboard(classId, new UserPrincipal(teacherUser));

        assertThat(resp.getStudentCount()).isEqualTo(0L);
        assertThat(resp.getAvgAiMessagesPerStudent()).isEqualTo(0.0);
        assertThat(resp.getAssignmentRates().getOnTimeRate()).isEqualTo(50.0);
        assertThat(resp.getAssignmentRates().getLateRate()).isEqualTo(25.0);
        assertThat(resp.getAssignmentRates().getPendingRate()).isEqualTo(25.0);
    }

    @Test
    void getClassroomStudentsTokenUsage_schoolAdminAccessFallbackTokensAndTeacherAccessDenied() {
        UUID classId = UUID.randomUUID();
        Classroom classroom = Classroom.builder().id(classId).school(school).teacher(teacherUser).dailyTokenQuota(1000).build();

        // Teacher not owning class -> AccessDeniedException
        User otherTeacher = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(school).build();
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classId, schoolId)).thenReturn(Optional.of(classroom));
        assertThatThrownBy(() -> dashboardService.getClassroomStudentsTokenUsage(
                classId, null, null, new UserPrincipal(otherTeacher)))
                .isInstanceOf(AccessDeniedException.class);

        // School admin with null pageable & search & projection with dailyTokensUsed == null (fallback to tokensUsedToday)
        StudentTokenUsageDetailProjection proj = mock(StudentTokenUsageDetailProjection.class);
        when(proj.getStudentId()).thenReturn(studentUser.getUid());
        when(proj.getFullName()).thenReturn("HS Nam");
        when(proj.getDailyTokensUsed()).thenReturn(null);
        when(proj.getTokensUsedToday()).thenReturn(250L);
        when(proj.getDailyBonusTokens()).thenReturn(100);
        when(proj.getTokensUsedTotal()).thenReturn(1500L);
        when(classStudentRepository.findStudentTokenUsageInClassroom(eq(classId), any(), eq("Nam"), any()))
                .thenReturn(new PageImpl<>(List.of(proj)));

        PaginatedResponse<StudentTokenUsageDetailDto> resp = dashboardService.getClassroomStudentsTokenUsage(
                classId, "  Nam ", null, new UserPrincipal(schoolAdminUser));

        assertThat(resp.getContent()).hasSize(1);
        assertThat(resp.getContent().get(0).getTokensUsedToday()).isEqualTo(250L);
        assertThat(resp.getContent().get(0).getEffectiveRemainingToday()).isEqualTo(850L);
    }

    @Test
    void getClassroomsTokenUsage_missingSchoolAndNullPageable_andTeacherClassesOverviewErrors() {
        when(schoolRepository.existsById(schoolId)).thenReturn(false);
        assertThatThrownBy(() -> dashboardService.getClassroomsTokenUsage(schoolId, null, null, null, "10A", null))
                .isInstanceOf(ResourceNotFoundException.class);

        // getTeacherClassesOverview: teacher not found
        when(userRepository.findById(teacherUser.getUid())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> dashboardService.getTeacherClassesOverview(new UserPrincipal(teacherUser)))
                .isInstanceOf(ResourceNotFoundException.class);

        // getTeacherClassesOverview: null projections
        when(userRepository.findById(teacherUser.getUid())).thenReturn(Optional.of(teacherUser));
        when(classroomRepository.findClassroomsTokenUsageForTeacher(eq(schoolId), eq(teacherUser.getUid()), any()))
                .thenReturn(null);
        TeacherClassesOverviewResponse overview = dashboardService.getTeacherClassesOverview(new UserPrincipal(teacherUser));
        assertThat(overview.getTotalClassroomsManaged()).isEqualTo(0);
        assertThat(overview.getClassrooms()).isEmpty();
    }

    private void setAuthPrincipal(UUID uid, String role) {
        AuthenticatedPrincipal principal = new AuthenticatedPrincipal("user@lhp.edu", uid.toString(), role);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }
}
