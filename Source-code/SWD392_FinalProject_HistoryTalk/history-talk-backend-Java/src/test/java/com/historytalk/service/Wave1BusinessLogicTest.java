package com.historytalk.service;

import com.historytalk.controller.school.SchoolLifecycleAndTokenController;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.assignment.CreateAssignmentRequest;
import com.historytalk.dto.classroom.BatchEnrollStudentRequest;
import com.historytalk.dto.classroom.TransferStudentRequest;
import com.historytalk.dto.classroom.UpdateClassroomRequest;
import com.historytalk.dto.dashboard.DashboardRevenueResponse;
import com.historytalk.dto.dashboard.DashboardSystemHealthResponse;
import com.historytalk.dto.school.AcademicYearRolloverPreviewResponse;
import com.historytalk.dto.school.AcademicYearRolloverRequest;
import com.historytalk.dto.school.AllocateStudentTokenRequest;
import com.historytalk.dto.school.CreateSchoolTokenPurchaseRequest;
import com.historytalk.dto.school.CreateStudentRequest;
import com.historytalk.dto.school.CreateTeacherRequest;
import com.historytalk.dto.school.CreateTokenBoostRequestDto;
import com.historytalk.dto.school.RenewSchoolSubscriptionRequest;
import com.historytalk.dto.school.ReviewTokenBoostRequestDto;
import com.historytalk.dto.school.SchoolResponse;
import com.historytalk.dto.school.SchoolTokenPurchaseResponse;
import com.historytalk.dto.school.StudentResponse;
import com.historytalk.entity.assignment.Assignment;
import com.historytalk.entity.assignment.AssignmentSubmission;
import com.historytalk.entity.classroom.ClassStudent;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.AccountStatus;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.EnterprisePackage;
import com.historytalk.entity.enums.PaymentOrderStatus;
import com.historytalk.entity.enums.PaymentOrderType;
import com.historytalk.entity.enums.SchoolStatus;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.entity.enums.TokenBoostRequestStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.payment.PaymentOrder;
import com.historytalk.entity.school.School;
import com.historytalk.entity.school.TokenBoostRequest;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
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
import com.historytalk.repository.assignment.AssignmentAntiCheatLogRepository;
import com.historytalk.repository.assignment.AssignmentRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import com.historytalk.repository.ClassLocalContentRepository;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
import com.historytalk.repository.payment.PaymentOrderRepository;
import com.historytalk.repository.payment.PaymentTransactionRepository;
import com.historytalk.repository.payment.TierRepository;
import com.historytalk.repository.payment.UserTierRepository;
import com.historytalk.repository.school.B2bQuoteRequestRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.repository.school.TokenBoostRequestRepository;
import com.historytalk.security.AuthenticatedPrincipal;
import com.historytalk.security.SchoolSubscriptionGuardInterceptor;
import com.historytalk.security.UserPrincipal;
import com.historytalk.service.assignment.StudentAssignmentServiceImpl;
import com.historytalk.service.assignment.TeacherAssignmentServiceImpl;
import com.historytalk.service.chat.AiServiceClient;
import com.historytalk.service.classroom.ClassroomServiceImpl;
import com.historytalk.service.classroom.ClassroomStudentServiceImpl;
import com.historytalk.service.classroom.SmartClassCodeGenerator;
import com.historytalk.service.dashboard.AnalyticsDashboardService;
import com.historytalk.service.dashboard.SystemDashboardServiceImpl;
import com.historytalk.service.payment.PaymentFulfillmentService;
import com.historytalk.service.payment.PaymentService;
import com.historytalk.service.quiz.QuizService;
import com.historytalk.service.school.AcademicLifecycleService;
import com.historytalk.service.school.AcademicLifecycleServiceImpl;
import com.historytalk.service.school.StudentManagementServiceImpl;
import com.historytalk.service.school.TeacherManagementServiceImpl;
import com.historytalk.service.school.token.StudentTokenAllocationServiceImpl;
import com.historytalk.service.school.token.TokenBoostRequestServiceImpl;
import com.historytalk.config.PayOSConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.payos.PayOS;
import vn.payos.model.v2.paymentRequests.CreatePaymentLinkRequest;
import vn.payos.model.v2.paymentRequests.CreatePaymentLinkResponse;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class Wave1BusinessLogicTest {

    private static UserPrincipal principalFor(User user) {
        return new UserPrincipal(user);
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    class ControllerAndLifecycleTests {
        @Mock private AcademicLifecycleService mockLifecycle;
        @Mock private TokenBoostRequestServiceImpl mockBoost;
        @InjectMocks private SchoolLifecycleAndTokenController controller;

        @Mock private SchoolRepository schoolRepository;
        @Mock private UserRepository userRepository;
        @Mock private ClassroomRepository classroomRepository;
        @Mock private ClassStudentRepository classStudentRepository;
        @Mock private AssignmentRepository assignmentRepository;
        @Mock private AssignmentSubmissionRepository assignmentSubmissionRepository;
        @InjectMocks private AcademicLifecycleServiceImpl lifecycleService;

        @Test
        @DisplayName("School Admin renew controller strips referenceDate and admin-only override fields")
        void schoolAdminRenew_stripsAdminOverridesAndReferenceDate() {
            UUID schoolId = UUID.randomUUID();
            User admin = User.builder().uid(UUID.randomUUID()).userName("admin").role(UserRole.SCHOOL_ADMIN)
                    .school(School.builder().id(schoolId).build()).build();
            when(mockLifecycle.renewSchoolSubscriptionForSchoolAdmin(any(), any()))
                    .thenReturn(SchoolResponse.builder().id(schoolId).build());

            RenewSchoolSubscriptionRequest dirty = RenewSchoolSubscriptionRequest.builder()
                    .packageType(EnterprisePackage.ENTERPRISE_MEDIUM)
                    .customTokenQuota(999_999)
                    .maxStudents(9999)
                    .maxTeachers(999)
                    .defaultDailyStudentQuota(2000)
                    .defaultDailyTeacherQuota(5000)
                    .subscriptionStartDate(LocalDate.of(2026, 9, 1))
                    .subscriptionEndDate(LocalDate.of(2030, 5, 31))
                    .referenceDate(LocalDate.of(2026, 5, 10))
                    .build();

            controller.schoolAdminRenewSubscription(principalFor(admin), dirty);

            ArgumentCaptor<RenewSchoolSubscriptionRequest> captor = ArgumentCaptor.forClass(RenewSchoolSubscriptionRequest.class);
            verify(mockLifecycle).renewSchoolSubscriptionForSchoolAdmin(any(), captor.capture());
            RenewSchoolSubscriptionRequest sanitized = captor.getValue();
            assertThat(sanitized.getPackageType()).isEqualTo(EnterprisePackage.ENTERPRISE_MEDIUM);
            assertThat(sanitized.getDefaultDailyStudentQuota()).isEqualTo(2000);
            assertThat(sanitized.getReferenceDate()).isNull();
            assertThat(sanitized.getCustomTokenQuota()).isNull();
            assertThat(sanitized.getMaxStudents()).isNull();
            assertThat(sanitized.getMaxTeachers()).isNull();
            assertThat(sanitized.getSubscriptionStartDate()).isNull();
            assertThat(sanitized.getSubscriptionEndDate()).isNull();
        }

        @Test
        @DisplayName("Rollover throws when 0 active classes and does not reset student daily counters")
        void rolloverAcademicYear_noActiveClasses_throwsWithoutMutatingStudents() {
            UUID schoolId = UUID.randomUUID();
            School school = School.builder().id(schoolId).schoolCode("BV").status(SchoolStatus.ACTIVE).build();
            User admin = User.builder().uid(UUID.randomUUID()).userName("admin").role(UserRole.SCHOOL_ADMIN).school(school).build();
            Classroom alreadyArchived = Classroom.builder().id(UUID.randomUUID()).status("ARCHIVED").academicYear(2026).build();

            when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
            when(classroomRepository.findBySchoolIdAndAcademicYearAndDeletedAtIsNull(schoolId, 2026))
                    .thenReturn(List.of(alreadyArchived));

            AcademicYearRolloverRequest req = AcademicYearRolloverRequest.builder()
                    .completedAcademicYear(2026)
                    .deactivateGraduatedGrade12(true)
                    .build();

            assertThatThrownBy(() -> lifecycleService.rolloverAcademicYear(principalFor(admin), req))
                    .isInstanceOf(InvalidRequestException.class);
            verify(userRepository, never()).saveAll(any());
        }

        @Test
        @DisplayName("Rollover preview returns active classes, open assignments, unsubmitted count and Grade 12 count")
        void rolloverPreview_returnsCounts() {
            UUID schoolId = UUID.randomUUID();
            School school = School.builder().id(schoolId).schoolCode("BV")
                    .subscriptionStartDate(LocalDate.of(2026, 9, 1)).build();
            User admin = User.builder().uid(UUID.randomUUID()).userName("admin").role(UserRole.SCHOOL_ADMIN).school(school).build();
            Classroom c12 = Classroom.builder().id(UUID.randomUUID()).gradeLevel(12).academicYear(2026).status("ACTIVE").build();
            UUID stu1 = UUID.randomUUID();

            when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
            when(classroomRepository.findBySchoolIdAndAcademicYearAndDeletedAtIsNull(schoolId, 2026))
                    .thenReturn(List.of(c12));
            when(assignmentRepository.findByClassroomIdInAndStatusAndDeletedAtIsNull(List.of(c12.getId()), AssignmentStatus.ACTIVE))
                    .thenReturn(List.of(Assignment.builder().id(UUID.randomUUID()).build()));
            when(assignmentSubmissionRepository.countUnsubmittedByClassroomIds(anyCollection(), anyCollection(), eq(AssignmentStatus.CANCELLED)))
                    .thenReturn(7L);
            when(classStudentRepository.findEnrolledStudentUids(c12.getId())).thenReturn(List.of(stu1));

            AcademicYearRolloverPreviewResponse preview = lifecycleService.getAcademicYearRolloverPreview(principalFor(admin), 2026);
            assertThat(preview.getActiveClassroomsCount()).isEqualTo(1);
            assertThat(preview.getOpenAssignmentsCount()).isEqualTo(1);
            assertThat(preview.getUnsubmittedSubmissionsCount()).isEqualTo(7);
            assertThat(preview.getActiveStudentsCount()).isEqualTo(1);
            assertThat(preview.getEstimatedGraduatingStudentsCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("Activate renewed standard package always snaps window to Sep 1 - May 31")
        void activateRenewedSubscription_standardPackage_snapsToSep1May31() {
            UUID schoolId = UUID.randomUUID();
            School school = School.builder()
                    .id(schoolId)
                    .schoolCode("BV")
                    .packageType(EnterprisePackage.ENTERPRISE_SMALL)
                    .renewedForNextYear(true)
                    .nextPackageType(EnterprisePackage.ENTERPRISE_MEDIUM)
                    .subscriptionStartDate(LocalDate.of(2025, 9, 1))
                    .subscriptionEndDate(LocalDate.of(2026, 5, 31))
                    .unallocatedTokenQuota(1_000_000)
                    .build();

            when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
            when(schoolRepository.save(any(School.class))).thenAnswer(inv -> inv.getArgument(0));

            SchoolResponse resp = lifecycleService.activateRenewedSubscription(schoolId, LocalDate.of(2026, 9, 10));
            assertThat(resp.getSubscriptionStartDate()).isEqualTo(LocalDate.of(2026, 9, 1));
            assertThat(resp.getSubscriptionEndDate()).isEqualTo(LocalDate.of(2027, 5, 31));
        }

        @Test
        @DisplayName("Activate renewed standard package with custom prior cycle preserves custom cycle length")
        void activateRenewedSubscription_standardPackageWithCustomPriorCycle_preservesCycleLength() {
            UUID schoolId = UUID.randomUUID();
            School school = School.builder()
                    .id(schoolId)
                    .schoolCode("BV")
                    .packageType(EnterprisePackage.ENTERPRISE_MEDIUM)
                    .renewedForNextYear(true)
                    .nextPackageType(EnterprisePackage.ENTERPRISE_MEDIUM)
                    .subscriptionStartDate(LocalDate.of(2025, 10, 15))
                    .subscriptionEndDate(LocalDate.of(2026, 6, 15))
                    .unallocatedTokenQuota(1_000_000)
                    .build();

            when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
            when(schoolRepository.save(any(School.class))).thenAnswer(inv -> inv.getArgument(0));

            SchoolResponse resp = lifecycleService.activateRenewedSubscription(schoolId, LocalDate.of(2026, 6, 15));
            assertThat(resp.getSubscriptionStartDate()).isEqualTo(LocalDate.of(2026, 6, 15));
            assertThat(resp.getSubscriptionEndDate()).isEqualTo(LocalDate.of(2026, 6, 15).plusDays(243));
        }

        @Test
        @DisplayName("Renew and activate with explicit custom dates applies exact nextSubscriptionStart/EndDate")
        void renewAndActivate_withExplicitCustomDates_appliesExactDates() {
            UUID schoolId = UUID.randomUUID();
            School school = School.builder()
                    .id(schoolId)
                    .schoolCode("BV")
                    .packageType(EnterprisePackage.ENTERPRISE_SMALL)
                    .subscriptionStartDate(LocalDate.of(2025, 10, 1))
                    .subscriptionEndDate(LocalDate.of(2026, 6, 30))
                    .unallocatedTokenQuota(2_000_000)
                    .build();

            when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
            when(schoolRepository.save(any(School.class))).thenAnswer(inv -> inv.getArgument(0));

            LocalDate nextStart = LocalDate.of(2026, 8, 15);
            LocalDate nextEnd = LocalDate.of(2027, 6, 15);
            SchoolResponse renewed = lifecycleService.renewSchoolSubscription(schoolId,
                    RenewSchoolSubscriptionRequest.builder()
                            .packageType(EnterprisePackage.ENTERPRISE_MEDIUM)
                            .subscriptionStartDate(nextStart)
                            .subscriptionEndDate(nextEnd)
                            .referenceDate(LocalDate.of(2026, 6, 10))
                            .build());
            assertThat(renewed.getNextSubscriptionStartDate()).isEqualTo(nextStart);
            assertThat(renewed.getNextSubscriptionEndDate()).isEqualTo(nextEnd);

            SchoolResponse activated = lifecycleService.activateRenewedSubscription(schoolId, LocalDate.of(2026, 6, 30));
            assertThat(activated.getSubscriptionStartDate()).isEqualTo(nextStart);
            assertThat(activated.getSubscriptionEndDate()).isEqualTo(nextEnd);
        }

        @Test
        @DisplayName("renewSchoolSubscription rejects half-specified or inverted custom dates")
        void renewSchoolSubscription_halfOrInvertedDates_throwsInvalidRequest() {
            UUID schoolId = UUID.randomUUID();
            School school = School.builder()
                    .id(schoolId)
                    .schoolCode("BV")
                    .subscriptionEndDate(LocalDate.of(2026, 5, 31))
                    .build();
            when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));

            assertThatThrownBy(() -> lifecycleService.renewSchoolSubscription(schoolId,
                    RenewSchoolSubscriptionRequest.builder()
                            .packageType(EnterprisePackage.ENTERPRISE_SMALL)
                            .subscriptionStartDate(LocalDate.of(2026, 9, 1))
                            .referenceDate(LocalDate.of(2026, 5, 15))
                            .build()))
                    .isInstanceOf(InvalidRequestException.class);

            assertThatThrownBy(() -> lifecycleService.renewSchoolSubscription(schoolId,
                    RenewSchoolSubscriptionRequest.builder()
                            .packageType(EnterprisePackage.ENTERPRISE_SMALL)
                            .subscriptionStartDate(LocalDate.of(2026, 9, 1))
                            .subscriptionEndDate(LocalDate.of(2026, 9, 1))
                            .referenceDate(LocalDate.of(2026, 5, 15))
                            .build()))
                    .isInstanceOf(InvalidRequestException.class);
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    class PaymentAndGuardTests {
        @Mock private PaymentOrderRepository paymentOrderRepository;
        @Mock private PaymentTransactionRepository paymentTransactionRepository;
        @Mock private TierRepository tierRepository;
        @Mock private UserTierRepository userTierRepository;
        @Mock private UserRepository userRepository;
        @Mock private SchoolRepository schoolRepository;
        @Mock(answer = org.mockito.Answers.RETURNS_DEEP_STUBS) private PayOS payOS;
        @Mock private PayOSConfig payOSConfig;
        @InjectMocks private PaymentService paymentService;
        @InjectMocks private PaymentFulfillmentService paymentFulfillmentService;
        @InjectMocks private SchoolSubscriptionGuardInterceptor guardInterceptor;

        @AfterEach
        void cleanSecurity() {
            SecurityContextHolder.clearContext();
        }

        @Test
        @DisplayName("createSchoolTokenPurchase cancels open school-wide topup orders across admins and checks max cap")
        void createSchoolTokenPurchase_closesSchoolWideOrdersAndRejectsExcess() throws Exception {
            UUID adminId = UUID.randomUUID();
            UUID schoolId = UUID.randomUUID();
            School school = School.builder().id(schoolId).schoolCode("BV").name("THPT BV").build();
            User admin = User.builder().uid(adminId).school(school).role(UserRole.SCHOOL_ADMIN).build();
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(
                            new AuthenticatedPrincipal("admin@bv.vn", adminId.toString(), "SCHOOL_ADMIN"),
                            null, List.of(new SimpleGrantedAuthority("ROLE_SCHOOL_ADMIN"))));

            when(userRepository.findById(adminId)).thenReturn(Optional.of(admin));
            assertThatThrownBy(() -> paymentService.createSchoolTokenPurchase(
                    CreateSchoolTokenPurchaseRequest.builder().tokens(1_000_000_001L).build()))
                    .isInstanceOf(InvalidRequestException.class);

            long otherAdminOrderCode = 987654321L;
            PaymentOrder openOrder = PaymentOrder.builder()
                    .orderCode(otherAdminOrderCode).status(PaymentOrderStatus.PENDING)
                    .expiredAt(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(5)).build();
            when(paymentOrderRepository.findOrderCodesBySchoolAndStatusAndType(
                    schoolId, PaymentOrderStatus.PENDING, PaymentOrderType.SCHOOL_TOKEN_TOPUP))
                    .thenReturn(List.of(otherAdminOrderCode));
            when(paymentOrderRepository.findOrderCodesByUserAndStatusAndType(
                    adminId, PaymentOrderStatus.PENDING, PaymentOrderType.SCHOOL_TOKEN_TOPUP))
                    .thenReturn(List.of());
            when(paymentOrderRepository.findByOrderCodeForUpdate(otherAdminOrderCode)).thenReturn(Optional.of(openOrder));
            when(payOSConfig.getReturnUrl()).thenReturn("https://historytalk.online/return");
            when(payOSConfig.getCancelUrl()).thenReturn("https://historytalk.online/cancel");
            CreatePaymentLinkResponse linkResp = mock(CreatePaymentLinkResponse.class);
            when(linkResp.getCheckoutUrl()).thenReturn("https://payos.vn/c");
            when(payOS.paymentRequests().create(any(CreatePaymentLinkRequest.class))).thenReturn(linkResp);
            when(paymentOrderRepository.save(any(PaymentOrder.class))).thenAnswer(inv -> {
                PaymentOrder o = inv.getArgument(0);
                if (o.getOrderId() == null) o.setOrderId(UUID.randomUUID());
                return o;
            });

            SchoolTokenPurchaseResponse resp = paymentService.createSchoolTokenPurchase(
                    CreateSchoolTokenPurchaseRequest.builder().tokens(100_000L).build());
            assertThat(openOrder.getStatus()).isEqualTo(PaymentOrderStatus.CANCELLED);
            assertThat(resp.getStatus()).isEqualTo("PENDING");
        }

        @Test
        @DisplayName("getSchoolTokenPurchaseHistory returns 1-indexed currentPage")
        void purchaseHistory_returnsOneIndexedPage() {
            UUID adminId = UUID.randomUUID();
            UUID schoolId = UUID.randomUUID();
            School school = School.builder().id(schoolId).name("BV").build();
            User admin = User.builder().uid(adminId).school(school).role(UserRole.SCHOOL_ADMIN).build();
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(
                            new AuthenticatedPrincipal("admin@bv.vn", adminId.toString(), "SCHOOL_ADMIN"),
                            null, List.of(new SimpleGrantedAuthority("ROLE_SCHOOL_ADMIN"))));
            when(userRepository.findById(adminId)).thenReturn(Optional.of(admin));
            when(paymentOrderRepository.findBySchoolIdAndOrderTypeOrderByCreatedAtDesc(
                    eq(schoolId), eq(PaymentOrderType.SCHOOL_TOKEN_TOPUP), any()))
                    .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 10), 0));

            PaginatedResponse<?> page = paymentService.getSchoolTokenPurchaseHistory(PageRequest.of(0, 10));
            assertThat(page.getCurrentPage()).isEqualTo(1);
        }

        @Test
        @DisplayName("Guard allows SCHOOL_ADMIN pre-start setup URIs and blocks TEACHER before subscriptionStartDate")
        void guard_preStartAllowsSchoolAdminAndBlocksTeacher() {
            UUID schoolId = UUID.randomUUID();
            School school = School.builder().id(schoolId).status(SchoolStatus.ACTIVE)
                    .subscriptionStartDate(LocalDate.now(ZoneOffset.UTC).plusDays(5))
                    .subscriptionEndDate(LocalDate.now(ZoneOffset.UTC).plusDays(200))
                    .build();
            UUID uid = UUID.randomUUID();
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(
                            new AuthenticatedPrincipal("a@bv.vn", uid.toString(), "SCHOOL_ADMIN"),
                            null, List.of(new SimpleGrantedAuthority("ROLE_SCHOOL_ADMIN"))));
            User schoolAdmin = User.builder().uid(uid).role(UserRole.SCHOOL_ADMIN).school(school).accountStatus(AccountStatus.ACTIVE).build();
            when(userRepository.findByIdWithSchool(uid)).thenReturn(Optional.of(schoolAdmin));

            assertThat(guardInterceptor.preHandle(
                    new MockHttpServletRequest("GET", "/api/v1/school-admin/students"), null, null)).isTrue();

            User teacher = User.builder().uid(uid).role(UserRole.TEACHER).school(school).accountStatus(AccountStatus.ACTIVE).build();
            when(userRepository.findByIdWithSchool(uid)).thenReturn(Optional.of(teacher));
            assertThatThrownBy(() -> guardInterceptor.preHandle(
                    new MockHttpServletRequest("POST", "/api/v1/teacher/assignments"), null, null))
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessageContaining("SCHOOL_SUBSCRIPTION_NOT_STARTED")
                    .hasMessageNotContaining("(01/09)");
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    class ClassroomAssignmentAndUserTests {
        @Mock private ClassroomRepository classroomRepository;
        @Mock private ClassStudentRepository classStudentRepository;
        @Mock private UserRepository userRepository;
        @Mock private SchoolRepository schoolRepository;
        @Mock private AssignmentRepository assignmentRepository;
        @Mock private AssignmentSubmissionRepository assignmentSubmissionRepository;
        @Mock private SmartClassCodeGenerator smartClassCodeGenerator;
        @Mock private PasswordEncoder passwordEncoder;
        @InjectMocks private ClassroomServiceImpl classroomService;
        @InjectMocks private ClassroomStudentServiceImpl classroomStudentService;
        @InjectMocks private TeacherManagementServiceImpl teacherManagementService;
        @InjectMocks private StudentManagementServiceImpl studentManagementService;

        @Test
        @DisplayName("Classroom blocks teacher changing status/grade and supports SchoolAdmin clearTeacher=true")
        void classroom_teacherLockAndClearTeacher() {
            UUID schoolId = UUID.randomUUID();
            UUID teacherUid = UUID.randomUUID();
            School school = School.builder().id(schoolId).schoolCode("BV").build();
            User teacher = User.builder().uid(teacherUid).role(UserRole.TEACHER).school(school).build();
            User admin = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_ADMIN).school(school).build();
            UUID classId = UUID.randomUUID();
            Classroom classroom = Classroom.builder().id(classId).school(school).teacher(teacher)
                    .className("10A1").gradeLevel(10).academicYear(2026).status("ACTIVE").build();

            when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classId, schoolId)).thenReturn(Optional.of(classroom));
            when(classroomRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            assertThatThrownBy(() -> classroomService.updateClassroom(
                    classId, UpdateClassroomRequest.builder().status("ARCHIVED").build(), principalFor(teacher)))
                    .isInstanceOf(AccessDeniedException.class);

            var updated = classroomService.updateClassroom(
                    classId, UpdateClassroomRequest.builder().clearTeacher(true).build(), principalFor(admin));
            assertThat(updated.getTeacher()).isNull();
        }

        @Test
        @DisplayName("Mid-year student transfer exempts old pending work and seeds open assignments in new class")
        void midYearTransfer_exemptsAndSeeds() {
            org.springframework.test.util.ReflectionTestUtils.setField(classroomStudentService, "assignmentRepository", assignmentRepository);
            org.springframework.test.util.ReflectionTestUtils.setField(classroomStudentService, "assignmentSubmissionRepository", assignmentSubmissionRepository);

            UUID schoolId = UUID.randomUUID();
            School school = School.builder().id(schoolId).schoolCode("BV").build();
            User admin = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_ADMIN).school(school).build();
            User student = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_STUDENT).school(school).build();
            Classroom fromClass = Classroom.builder().id(UUID.randomUUID()).school(school).className("10A1").status("ACTIVE").build();
            Classroom toClass = Classroom.builder().id(UUID.randomUUID()).school(school).className("10A2").status("ACTIVE").build();
            Assignment openAssign = Assignment.builder().id(UUID.randomUUID()).classroom(toClass)
                    .status(AssignmentStatus.ACTIVE).deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(2)).build();

            when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(fromClass.getId(), schoolId)).thenReturn(Optional.of(fromClass));
            when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(toClass.getId(), schoolId)).thenReturn(Optional.of(toClass));
            when(classStudentRepository.findByClassroomIdAndStudentUid(fromClass.getId(), student.getUid()))
                    .thenReturn(Optional.of(ClassStudent.builder().classroom(fromClass).student(student).status("ACTIVE").build()));
            when(classStudentRepository.findByClassroomIdAndStudentUid(toClass.getId(), student.getUid()))
                    .thenReturn(Optional.empty());
            when(assignmentRepository.findByClassroomIdInAndStatusAndDeletedAtIsNull(List.of(toClass.getId()), AssignmentStatus.ACTIVE))
                    .thenReturn(List.of(openAssign));
            when(assignmentSubmissionRepository.existsByAssignmentIdAndStudentUid(openAssign.getId(), student.getUid()))
                    .thenReturn(false);

            classroomStudentService.transferStudents(fromClass.getId(),
                    TransferStudentRequest.builder().targetClassroomId(toClass.getId()).studentIds(List.of(student.getUid())).build(),
                    principalFor(admin));

            verify(assignmentSubmissionRepository).exemptUnsubmittedByStudentAndClassroom(
                    eq(student.getUid()), eq(fromClass.getId()), anyCollection());
            verify(assignmentSubmissionRepository).saveAll(any());
        }

        @Test
        @DisplayName("Teacher lock blocked while owning active class, and maxTeachers / maxStudents caps enforced")
        void teacherAndStudentCapsAndLockGuard() {
            org.springframework.test.util.ReflectionTestUtils.setField(teacherManagementService, "classroomRepository", classroomRepository);
            org.springframework.test.util.ReflectionTestUtils.setField(studentManagementService, "classroomRepository", classroomRepository);
            org.springframework.test.util.ReflectionTestUtils.setField(studentManagementService, "classStudentRepository", classStudentRepository);
            org.springframework.test.util.ReflectionTestUtils.setField(studentManagementService, "assignmentSubmissionRepository", assignmentSubmissionRepository);

            UUID schoolId = UUID.randomUUID();
            School school = School.builder().id(schoolId).schoolCode("BV").maxTeachers(1).maxStudents(1)
                    .defaultDailyTeacherQuota(5000).defaultDailyStudentQuota(2000).unallocatedTokenQuota(50000).build();
            UUID teacherId = UUID.randomUUID();
            User teacher = User.builder().uid(teacherId).role(UserRole.TEACHER).school(school).userName("gv1").build();

            when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
            when(userRepository.countBySchoolIdAndRole(schoolId, UserRole.TEACHER)).thenReturn(1L);
            assertThatThrownBy(() -> teacherManagementService.createTeacher(
                    CreateTeacherRequest.builder().fullName("GV 2").email("gv2@bv.vn").build(), schoolId))
                    .isInstanceOf(InvalidRequestException.class);

            when(userRepository.findById(teacherId)).thenReturn(Optional.of(teacher));
            when(classroomRepository.findBySchoolIdAndTeacher_UidAndStatusAndDeletedAtIsNull(schoolId, teacherId, "ACTIVE"))
                    .thenReturn(List.of(Classroom.builder().className("10A1").build()));
            assertThatThrownBy(() -> teacherManagementService.updateTeacherStatus(teacherId, schoolId, false))
                    .isInstanceOf(InvalidRequestException.class)
                    .hasMessageContaining("10A1");

            when(userRepository.countBySchoolIdAndRole(schoolId, UserRole.SCHOOL_STUDENT)).thenReturn(1L);
            assertThatThrownBy(() -> studentManagementService.createStudent(
                    schoolId, CreateStudentRequest.builder().fullName("HS 2").build()))
                    .isInstanceOf(InvalidRequestException.class);

            school.setMaxStudents(10);
            when(userRepository.countBySchoolIdAndRole(schoolId, UserRole.SCHOOL_STUDENT)).thenReturn(0L);
            when(passwordEncoder.encode(anyString())).thenReturn("ENC");
            when(userRepository.save(any(User.class))).thenAnswer(inv -> {
                User u = inv.getArgument(0);
                u.setUid(UUID.randomUUID());
                return u;
            });
            StudentResponse created = studentManagementService.createStudent(
                    schoolId, CreateStudentRequest.builder().fullName("Nguyen Van A").build());
            assertThat(created.getInitialPassword()).endsWith("@" + Year.now(ZoneOffset.UTC).getValue());
        }
    }

    @Nested
    @ExtendWith(MockitoExtension.class)
    class AssignmentDeadlineTokenAndDashboardTests {
        @Mock private AssignmentRepository assignmentRepository;
        @Mock private AssignmentSubmissionRepository assignmentSubmissionRepository;
        @Mock private AssignmentAntiCheatLogRepository assignmentAntiCheatLogRepository;
        @Mock private ClassroomRepository classroomRepository;
        @Mock private ClassStudentRepository classStudentRepository;
        @Mock private UserRepository userRepository;
        @Mock private SchoolRepository schoolRepository;
        @Mock private HistoricalContextRepository historicalContextRepository;
        @Mock private CharacterRepository characterRepository;
        @Mock private QuizRepository quizRepository;
        @Mock private QuestionRepository questionRepository;
        @Mock private QuizSessionRepository quizSessionRepository;
        @Mock private QuizService quizService;
        @Mock private MessageRepository messageRepository;
        @Mock private ChatSessionRepository chatSessionRepository;
        @Mock private ClassLocalContentRepository classLocalContentRepository;
        @InjectMocks private TeacherAssignmentServiceImpl teacherAssignmentService;
        @InjectMocks private StudentAssignmentServiceImpl studentAssignmentService;

        @Mock private TokenBoostRequestRepository tokenBoostRequestRepository;
        @InjectMocks private TokenBoostRequestServiceImpl tokenBoostRequestService;
        @InjectMocks private StudentTokenAllocationServiceImpl studentTokenAllocationService;

        @Test
        @DisplayName("Assignment deadline cannot exceed school subscriptionEndDate and student cannot submit MISSED")
        void assignmentDeadlineCapAndMissedBlock() {
            org.springframework.test.util.ReflectionTestUtils.setField(teacherAssignmentService, "schoolRepository", schoolRepository);
            org.springframework.test.util.ReflectionTestUtils.setField(studentAssignmentService, "classStudentRepository", classStudentRepository);

            UUID schoolId = UUID.randomUUID();
            UUID teacherUid = UUID.randomUUID();
            School school = School.builder().id(schoolId).subscriptionEndDate(LocalDate.now(ZoneOffset.UTC).plusDays(5)).build();
            User teacher = User.builder().uid(teacherUid).role(UserRole.TEACHER).school(school).build();
            Classroom classroom = Classroom.builder().id(UUID.randomUUID()).school(school).teacher(teacher).status("ACTIVE").build();
            UUID targetId = UUID.randomUUID();
            com.historytalk.entity.historicalContext.HistoricalContext ctx =
                    com.historytalk.entity.historicalContext.HistoricalContext.builder().contextId(targetId).name("Bạch Đằng").build();

            when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroom.getId(), schoolId))
                    .thenReturn(Optional.of(classroom));
            when(historicalContextRepository.findById(targetId)).thenReturn(Optional.of(ctx));

            CreateAssignmentRequest req = CreateAssignmentRequest.builder()
                    .classId(classroom.getId())
                    .title("Deadline quá năm học")
                    .assignmentType(AssignmentType.CONTEXT_READING)
                    .targetId(targetId)
                    .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(15))
                    .build();
            assertThatThrownBy(() -> teacherAssignmentService.createAssignment(req, principalFor(teacher)))
                    .isInstanceOf(InvalidRequestException.class)
                    .hasMessageContaining("kết thúc năm học");

            UUID studentUid = UUID.randomUUID();
            User student = User.builder().uid(studentUid).role(UserRole.SCHOOL_STUDENT).build();
            Assignment assign = Assignment.builder().id(UUID.randomUUID()).status(AssignmentStatus.ACTIVE).build();
            AssignmentSubmission missed = AssignmentSubmission.builder().assignment(assign).student(student).status(SubmissionStatus.MISSED).build();
            when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assign.getId(), studentUid)).thenReturn(Optional.of(missed));
            assertThatThrownBy(() -> studentAssignmentService.startAssignment(assign.getId(), principalFor(student)))
                    .isInstanceOf(InvalidRequestException.class);
        }

        @Test
        @DisplayName("TokenBoost enforces BR-26 homeroom check, rejects stale requestDate and deactivated student")
        void tokenBoostBr26AndStaleBlock() {
            UUID schoolId = UUID.randomUUID();
            School school = School.builder().id(schoolId).schoolCode("BV").unallocatedTokenQuota(10000).build();
            User teacher = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(school).build();
            User otherTeacher = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(school).build();
            User admin = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_ADMIN).school(school).build();
            User student = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_STUDENT).school(school).build();
            Classroom otherClass = Classroom.builder().id(UUID.randomUUID()).teacher(otherTeacher).school(school).build();

            when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
            when(userRepository.findById(student.getUid())).thenReturn(Optional.of(student));
            when(classStudentRepository.findActiveClassroomsByStudentUid(student.getUid())).thenReturn(List.of(otherClass));

            assertThatThrownBy(() -> tokenBoostRequestService.createTeacherAdminTicket(
                    principalFor(teacher),
                    CreateTokenBoostRequestDto.builder().studentId(student.getUid()).requestedTokens(500).reason("Cần ôn").build()))
                    .isInstanceOf(AccessDeniedException.class);

            UUID reqId = UUID.randomUUID();
            TokenBoostRequest staleTicket = TokenBoostRequest.builder()
                    .id(reqId).school(school).student(student).requester(student)
                    .requestedTokens(500).status(TokenBoostRequestStatus.PENDING_ADMIN)
                    .requestDate(LocalDate.now(ZoneOffset.UTC).minusDays(1)).build();
            when(userRepository.findById(admin.getUid())).thenReturn(Optional.of(admin));
            when(tokenBoostRequestRepository.findByIdForUpdate(reqId)).thenReturn(Optional.of(staleTicket));
            assertThatThrownBy(() -> tokenBoostRequestService.reviewBoostRequest(
                    principalFor(admin), reqId, ReviewTokenBoostRequestDto.builder().action("APPROVE").build()))
                    .isInstanceOf(InvalidRequestException.class)
                    .hasMessageContaining("hết hạn");

            User deactivated = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_STUDENT)
                    .school(school).accountStatus(AccountStatus.DEACTIVATED).build();
            when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
            when(userRepository.findByIdForUpdate(deactivated.getUid())).thenReturn(Optional.of(deactivated));
            assertThatThrownBy(() -> studentTokenAllocationService.allocateTokens(
                    schoolId, AllocateStudentTokenRequest.builder().studentId(deactivated.getUid()).tokenAmount(1000).build()))
                    .isInstanceOf(InvalidRequestException.class);
        }

        @Test
        @DisplayName("SystemDashboard enforces 366-day max range and checks AI health & B2B contracts")
        void systemDashboardRangeAndAiHealth() {
            UserRepository ur = mock(UserRepository.class);
            HistoricalContextRepository hcr = mock(HistoricalContextRepository.class);
            CharacterRepository cr = mock(CharacterRepository.class);
            DocumentRepository dr = mock(DocumentRepository.class);
            ChatSessionRepository csr = mock(ChatSessionRepository.class);
            MessageRepository mr = mock(MessageRepository.class);
            PaymentOrderRepository por = mock(PaymentOrderRepository.class);
            PaymentTransactionRepository ptr = mock(PaymentTransactionRepository.class);
            TierRepository tr = mock(TierRepository.class);
            UserTierRepository utr = mock(UserTierRepository.class);
            QuizRepository qr = mock(QuizRepository.class);
            QuizSessionRepository qsr = mock(QuizSessionRepository.class);
            QuizAnswerDetailRepository qadr = mock(QuizAnswerDetailRepository.class);
            @SuppressWarnings("unchecked")
            ObjectProvider<HealthEndpoint> hp = mock(ObjectProvider.class);
            SchoolRepository sr = mock(SchoolRepository.class);
            AnalyticsDashboardService ads = mock(AnalyticsDashboardService.class);
            B2bQuoteRequestRepository b2bRepo = mock(B2bQuoteRequestRepository.class);
            AiServiceClient aiClient = mock(AiServiceClient.class);

            SystemDashboardServiceImpl sys = new SystemDashboardServiceImpl(
                    ur, hcr, cr, dr, csr, mr, por, ptr, tr, utr, qr, qsr, qadr,
                    new SimpleMeterRegistry(), hp, sr, ads);
            org.springframework.test.util.ReflectionTestUtils.setField(sys, "b2bQuoteRequestRepository", b2bRepo);
            org.springframework.test.util.ReflectionTestUtils.setField(sys, "aiServiceClient", aiClient);

            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            assertThatThrownBy(() -> sys.getRevenue(today.minusDays(367), today, "day", "ALL"))
                    .isInstanceOf(InvalidRequestException.class);

            when(b2bRepo.sumApprovedContractValue()).thenReturn(90_000_000L);
            when(mr.sumAllTokensUsed()).thenReturn(1_000L);
            DashboardRevenueResponse rev = sys.getRevenue(today.minusDays(300), today, "month", "ALL");
            assertThat(rev.getSummary().getB2bApprovedContractValue()).isEqualTo(90_000_000L);
            assertThat(rev.getSummary().getEstimatedAiCostVnd()).isEqualTo(50L);

            when(aiClient.isHealthy()).thenReturn(false);
            DashboardSystemHealthResponse health = sys.getSystemHealth();
            assertThat(health.getAiServiceUp()).isFalse();
        }
    }
}
