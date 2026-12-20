package com.historytalk.service.school;

import com.historytalk.dto.school.AcademicYearRolloverRequest;
import com.historytalk.dto.school.AcademicYearRolloverResponse;
import com.historytalk.dto.school.DeactivateStudentRequest;
import com.historytalk.dto.school.RenewSchoolSubscriptionRequest;
import com.historytalk.dto.school.SchoolResponse;
import com.historytalk.dto.school.StudentResponse;
import com.historytalk.dto.school.TopUpSchoolTokensRequest;
import com.historytalk.entity.assignment.Assignment;
import com.historytalk.entity.classroom.ClassStudent;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.AccountStatus;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.EnterprisePackage;
import com.historytalk.entity.enums.SchoolStatus;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.assignment.AssignmentRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AcademicLifecycleServiceImplTest {

    @Mock
    private SchoolRepository schoolRepository;

    @Mock
    private ClassroomRepository classroomRepository;

    @Mock
    private ClassStudentRepository classStudentRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private AssignmentRepository assignmentRepository;

    @Mock
    private AssignmentSubmissionRepository assignmentSubmissionRepository;

    @InjectMocks
    private AcademicLifecycleServiceImpl academicLifecycleService;

    private School school;
    private User schoolAdmin;
    private UserPrincipal schoolAdminPrincipal;

    @BeforeEach
    void setUp() {
        school = School.builder()
                .id(UUID.randomUUID())
                .name("THPT Chuyên Lê Hồng Phong")
                .schoolCode("LHP-HCM")
                .packageType(EnterprisePackage.ENTERPRISE_SMALL)
                .totalSchoolTokenQuota(435_750_000)
                .unallocatedTokenQuota(1_000_000)
                .defaultDailyStudentQuota(5_000)
                .subscriptionStartDate(LocalDate.of(2025, 9, 1))
                .subscriptionEndDate(LocalDate.of(2026, 5, 31))
                .status(SchoolStatus.ACTIVE)
                .build();

        schoolAdmin = User.builder()
                .uid(UUID.randomUUID())
                .userName("lhp_admin")
                .email("admin@lhp.edu.vn")
                .role(UserRole.SCHOOL_ADMIN)
                .school(school)
                .build();

        schoolAdminPrincipal = new UserPrincipal(schoolAdmin);
    }

    @Test
    @DisplayName("US-SP7-14: Renewing subscription in May succeeds and sets renewedForNextYear=true")
    void renewSchoolSubscription_InMay_Success() {
        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(schoolRepository.save(any(School.class))).thenAnswer(inv -> inv.getArgument(0));

        RenewSchoolSubscriptionRequest request = RenewSchoolSubscriptionRequest.builder()
                .packageType(EnterprisePackage.ENTERPRISE_MEDIUM)
                .referenceDate(LocalDate.of(2026, 5, 15))
                .build();

        SchoolResponse response = academicLifecycleService.renewSchoolSubscription(school.getId(), request);

        assertTrue(response.getRenewedForNextYear());
        assertEquals(EnterprisePackage.ENTERPRISE_MEDIUM, response.getNextPackageType());
    }

    @Test
    @DisplayName("US-SP7-14: School Admin renews subscription via principal")
    void renewSchoolSubscriptionForSchoolAdmin_Success() {
        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(schoolRepository.save(any(School.class))).thenAnswer(inv -> inv.getArgument(0));

        RenewSchoolSubscriptionRequest request = RenewSchoolSubscriptionRequest.builder()
                .packageType(EnterprisePackage.ENTERPRISE_MEDIUM)
                .referenceDate(LocalDate.of(2026, 5, 15))
                .build();

        SchoolResponse response = academicLifecycleService.renewSchoolSubscriptionForSchoolAdmin(
                schoolAdminPrincipal, request);

        assertTrue(response.getRenewedForNextYear());
        assertEquals(EnterprisePackage.ENTERPRISE_MEDIUM, response.getNextPackageType());
    }

    @Test
    @DisplayName("Custom Package Renewal: Keep existing custom scale retains previous base quota")
    void renewSchoolSubscription_CustomPackage_KeepExistingScale_Success() {
        school.setPackageType(EnterprisePackage.ENTERPRISE_CUSTOM);
        school.setBaseCustomTokenQuota(1_200_000_000);
        school.setTotalSchoolTokenQuota(1_250_000_000); // 1.2B base + 50M top-up

        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(schoolRepository.save(any(School.class))).thenAnswer(inv -> inv.getArgument(0));

        RenewSchoolSubscriptionRequest request = RenewSchoolSubscriptionRequest.builder()
                .packageType(EnterprisePackage.ENTERPRISE_CUSTOM)
                .referenceDate(LocalDate.of(2026, 5, 10))
                .build();

        SchoolResponse response = academicLifecycleService.renewSchoolSubscription(school.getId(), request);

        assertTrue(response.getRenewedForNextYear());
        assertEquals(EnterprisePackage.ENTERPRISE_CUSTOM, response.getNextPackageType());
        assertEquals(1_200_000_000, response.getNextCustomTokenQuota());
    }

    @Test
    @DisplayName("Custom Package Renewal: Adjust scale sets new custom quota and caps")
    void renewSchoolSubscription_CustomPackage_AdjustScale_Success() {
        school.setPackageType(EnterprisePackage.ENTERPRISE_CUSTOM);
        school.setBaseCustomTokenQuota(1_000_000_000);

        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(schoolRepository.save(any(School.class))).thenAnswer(inv -> inv.getArgument(0));

        RenewSchoolSubscriptionRequest request = RenewSchoolSubscriptionRequest.builder()
                .packageType(EnterprisePackage.ENTERPRISE_CUSTOM)
                .customTokenQuota(1_600_000_000)
                .maxStudents(2200)
                .maxTeachers(60)
                .referenceDate(LocalDate.of(2026, 5, 10))
                .build();

        SchoolResponse response = academicLifecycleService.renewSchoolSubscription(school.getId(), request);

        assertTrue(response.getRenewedForNextYear());
        assertEquals(EnterprisePackage.ENTERPRISE_CUSTOM, response.getNextPackageType());
        assertEquals(1_600_000_000, response.getNextCustomTokenQuota());
    }

    @Test
    @DisplayName("Custom Package Renewal: Standard package switching to Custom without customTokenQuota throws error")
    void renewSchoolSubscription_StandardSwitchToCustom_WithoutQuota_ThrowsInvalidRequest() {
        school.setPackageType(EnterprisePackage.ENTERPRISE_SMALL);
        school.setBaseCustomTokenQuota(null);
        school.setTotalSchoolTokenQuota(0);

        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));

        RenewSchoolSubscriptionRequest request = RenewSchoolSubscriptionRequest.builder()
                .packageType(EnterprisePackage.ENTERPRISE_CUSTOM)
                .referenceDate(LocalDate.of(2026, 5, 10))
                .build();

        assertThrows(InvalidRequestException.class,
                () -> academicLifecycleService.renewSchoolSubscription(school.getId(), request));
    }

    @Test
    @DisplayName("US-SP7-14: Renewing subscription outside May is rejected")
    void renewSchoolSubscription_OutsideMay_ThrowsInvalidRequest() {
        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));

        RenewSchoolSubscriptionRequest request = RenewSchoolSubscriptionRequest.builder()
                .packageType(EnterprisePackage.ENTERPRISE_MEDIUM)
                .referenceDate(LocalDate.of(2026, 4, 20))
                .build();

        assertThrows(InvalidRequestException.class,
                () -> academicLifecycleService.renewSchoolSubscription(school.getId(), request));
    }

    @Test
    @DisplayName("US-SP7-14: Activating renewed subscription on Sep 1 rolls over 20% of unused pool and sets 01/09 - 31/05 cycle")
    void activateRenewedSubscription_Sep1_SuccessWith20PercentRollover() {
        school.setRenewedForNextYear(true);
        school.setNextPackageType(EnterprisePackage.ENTERPRISE_SMALL); // 435,750,000
        school.setUnallocatedTokenQuota(1_000_000); // 20% rollover = 200,000

        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(schoolRepository.save(any(School.class))).thenAnswer(inv -> inv.getArgument(0));

        SchoolResponse response = academicLifecycleService.activateRenewedSubscription(
                school.getId(), LocalDate.of(2026, 9, 1));

        assertEquals(435_950_000, response.getTotalSchoolTokenQuota());
        assertEquals(435_950_000, response.getUnallocatedTokenQuota());
        assertEquals(LocalDate.of(2026, 9, 1), response.getSubscriptionStartDate());
        assertEquals(LocalDate.of(2027, 5, 31), response.getSubscriptionEndDate());
        assertFalse(response.getRenewedForNextYear());
        assertEquals(SchoolStatus.ACTIVE, response.getStatus());
    }

    @Test
    @DisplayName("Custom Package Activation: Custom package retains contracted quota + 20% rollover")
    void activateRenewedSubscription_CustomPackage_CalculatesRolloverCorrectly() {
        school.setPackageType(EnterprisePackage.ENTERPRISE_CUSTOM);
        school.setRenewedForNextYear(true);
        school.setNextPackageType(EnterprisePackage.ENTERPRISE_CUSTOM);
        school.setNextCustomTokenQuota(1_200_000_000);
        school.setUnallocatedTokenQuota(50_000_000); // 20% rollover = 10,000,000

        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(schoolRepository.save(any(School.class))).thenAnswer(inv -> inv.getArgument(0));

        SchoolResponse response = academicLifecycleService.activateRenewedSubscription(
                school.getId(), LocalDate.of(2026, 9, 1));

        assertEquals(EnterprisePackage.ENTERPRISE_CUSTOM, response.getPackageType());
        // 1,200,000,000 + (50,000,000 * 20%) = 1,210,000,000
        assertEquals(1_210_000_000, response.getTotalSchoolTokenQuota());
        assertEquals(1_210_000_000, response.getUnallocatedTokenQuota());
        assertEquals(1_200_000_000, response.getBaseCustomTokenQuota());
        assertFalse(response.getRenewedForNextYear());
        assertNull(response.getNextPackageType());
        assertNull(response.getNextCustomTokenQuota());
    }

    @Test
    @DisplayName("Package Switch Activation: Custom switches to Medium with 20% rollover")
    void activateRenewedSubscription_CustomToMedium_CalculatesRolloverCorrectly() {
        school.setPackageType(EnterprisePackage.ENTERPRISE_CUSTOM);
        school.setRenewedForNextYear(true);
        school.setNextPackageType(EnterprisePackage.ENTERPRISE_MEDIUM); // 1,016,750,000
        school.setUnallocatedTokenQuota(40_000_000); // 20% rollover = 8,000,000

        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(schoolRepository.save(any(School.class))).thenAnswer(inv -> inv.getArgument(0));

        SchoolResponse response = academicLifecycleService.activateRenewedSubscription(
                school.getId(), LocalDate.of(2026, 9, 1));

        assertEquals(EnterprisePackage.ENTERPRISE_MEDIUM, response.getPackageType());
        // 1,016,750,000 + (40,000,000 * 20%) = 1,024,750,000
        assertEquals(1_024_750_000, response.getTotalSchoolTokenQuota());
        assertEquals(1_024_750_000, response.getUnallocatedTokenQuota());
        assertNull(response.getBaseCustomTokenQuota());
    }

    @Test
    @DisplayName("Package Switch Activation: Small switches to Custom with 20% rollover")
    void activateRenewedSubscription_SmallToCustom_CalculatesRolloverCorrectly() {
        school.setPackageType(EnterprisePackage.ENTERPRISE_SMALL);
        school.setRenewedForNextYear(true);
        school.setNextPackageType(EnterprisePackage.ENTERPRISE_CUSTOM);
        school.setNextCustomTokenQuota(800_000_000);
        school.setUnallocatedTokenQuota(20_000_000); // 20% rollover = 4,000,000

        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(schoolRepository.save(any(School.class))).thenAnswer(inv -> inv.getArgument(0));

        SchoolResponse response = academicLifecycleService.activateRenewedSubscription(
                school.getId(), LocalDate.of(2026, 9, 1));

        assertEquals(EnterprisePackage.ENTERPRISE_CUSTOM, response.getPackageType());
        // 800,000,000 + (20,000,000 * 20%) = 804,000,000
        assertEquals(804_000_000, response.getTotalSchoolTokenQuota());
        assertEquals(804_000_000, response.getUnallocatedTokenQuota());
        assertEquals(800_000_000, response.getBaseCustomTokenQuota());
    }

    @Test
    @DisplayName("US-SP7-14: Mid-year top-up adds tokens to pool without changing subscriptionEndDate")
    void topUpSchoolTokens_Success() {
        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(schoolRepository.save(any(School.class))).thenAnswer(inv -> inv.getArgument(0));

        TopUpSchoolTokensRequest request = TopUpSchoolTokensRequest.builder()
                .additionalTokens(500_000)
                .note("Mua thêm token học kỳ 2")
                .build();

        SchoolResponse response = academicLifecycleService.topUpSchoolTokens(school.getId(), request);

        assertEquals(436_250_000, response.getTotalSchoolTokenQuota());
        assertEquals(1_500_000, response.getUnallocatedTokenQuota());
        assertEquals(LocalDate.of(2026, 5, 31), response.getSubscriptionEndDate());
    }

    @Test
    @DisplayName("US-SP7-18: Academic year rollover archives old classes, reclaims tokens, and deactivates Grade 12 graduates")
    void rolloverAcademicYear_ArchivesAndDeactivatesGraduates() {
        Classroom grade10 = Classroom.builder()
                .id(UUID.randomUUID())
                .className("10A1")
                .gradeLevel(10)
                .academicYear(2025)
                .status("ACTIVE")
                .build();

        Classroom grade12 = Classroom.builder()
                .id(UUID.randomUUID())
                .className("12A1")
                .gradeLevel(12)
                .academicYear(2025)
                .status("ACTIVE")
                .build();

        User gradStudent = User.builder()
                .uid(UUID.randomUUID())
                .userName("lhp_hs_1201")
                .role(UserRole.SCHOOL_STUDENT)
                .accountStatus(AccountStatus.ACTIVE)
                .school(school)
                .token(500)
                .build();

        Assignment activeAssignment = Assignment.builder()
                .id(UUID.randomUUID())
                .classroom(grade10)
                .title("Bài tập năm cũ")
                .status(AssignmentStatus.ACTIVE)
                .build();

        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(classroomRepository.findBySchoolIdAndAcademicYearAndDeletedAtIsNull(school.getId(), 2025))
                .thenReturn(List.of(grade10, grade12));
        when(assignmentRepository.findByClassroomIdInAndStatusAndDeletedAtIsNull(
                List.of(grade10.getId(), grade12.getId()), AssignmentStatus.ACTIVE))
                .thenReturn(List.of(activeAssignment));
        when(assignmentSubmissionRepository.finalizeUnsubmittedByClassroomIds(
                List.of(grade10.getId(), grade12.getId()),
                List.of(SubmissionStatus.NOT_STARTED, SubmissionStatus.IN_PROGRESS),
                AssignmentStatus.CANCELLED,
                SubmissionStatus.MISSED,
                BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)))
                .thenReturn(3);
        when(classStudentRepository.findEnrolledStudentUids(grade12.getId()))
                .thenReturn(List.of(gradStudent.getUid()));
        when(userRepository.findBySchoolIdAndRoleAndDeletedAtIsNull(school.getId(), UserRole.SCHOOL_STUDENT))
                .thenReturn(List.of(gradStudent));
        when(userRepository.findById(gradStudent.getUid())).thenReturn(Optional.of(gradStudent));
        ClassStudent grade12Enrollment = ClassStudent.builder()
                .classroom(grade12).student(gradStudent).status("ACTIVE").build();
        when(classStudentRepository.findByStudentUidAndStatus(gradStudent.getUid(), "ACTIVE"))
                .thenReturn(List.of(grade12Enrollment));

        AcademicYearRolloverRequest request = AcademicYearRolloverRequest.builder()
                .completedAcademicYear(2025)
                .deactivateGraduatedGrade12(true)
                .build();

        AcademicYearRolloverResponse response = academicLifecycleService.rolloverAcademicYear(
                schoolAdminPrincipal, request);

        assertEquals(2, response.getArchivedClassroomsCount());
        assertEquals("ARCHIVED", grade10.getStatus());
        assertEquals("ARCHIVED", grade12.getStatus());
        assertEquals(AssignmentStatus.ARCHIVED, activeAssignment.getStatus());
        verify(assignmentRepository).saveAll(List.of(activeAssignment));
        verify(assignmentSubmissionRepository).finalizeUnsubmittedByClassroomIds(
                List.of(grade10.getId(), grade12.getId()),
                List.of(SubmissionStatus.NOT_STARTED, SubmissionStatus.IN_PROGRESS),
                AssignmentStatus.CANCELLED,
                SubmissionStatus.MISSED,
                BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        assertEquals(0L, response.getReclaimedTokensToPool());
        assertEquals(1, response.getDeactivatedGraduatedStudentsCount());
        assertEquals(AccountStatus.DEACTIVATED, gradStudent.getAccountStatus());
        assertNotNull(gradStudent.getDeletedAt());
        assertEquals("ACTIVE", grade12Enrollment.getStatus(), "archived class must keep its graduates");
        assertEquals(1_000_000, response.getRemainingSchoolTokenPool());
    }

    @Test
    @DisplayName("US-SP7-18: Deactivating transferred student blocks login while keeping school shared pool intact")
    void deactivateStudentAccount_Success() {
        User student = User.builder()
                .uid(UUID.randomUUID())
                .userName("lhp_hs_1005")
                .studentCode("HS1005")
                .fullName("Lê Hoàng Nam")
                .role(UserRole.SCHOOL_STUDENT)
                .accountStatus(AccountStatus.ACTIVE)
                .school(school)
                .token(800)
                .build();

        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));
        when(userRepository.findById(student.getUid())).thenReturn(Optional.of(student));
        ClassStudent archivedEnrollment = ClassStudent.builder()
                .classroom(Classroom.builder().id(UUID.randomUUID()).className("10A1").status("ARCHIVED").build())
                .student(student).status("ACTIVE").build();
        ClassStudent currentEnrollment = ClassStudent.builder()
                .classroom(Classroom.builder().id(UUID.randomUUID()).className("11A1").status("ACTIVE").build())
                .student(student).status("ACTIVE").build();
        when(classStudentRepository.findByStudentUidAndStatus(student.getUid(), "ACTIVE"))
                .thenReturn(List.of(archivedEnrollment, currentEnrollment));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        DeactivateStudentRequest request = DeactivateStudentRequest.builder()
                .reason("TRANSFERRED_SCHOOL")
                .build();

        StudentResponse response = academicLifecycleService.deactivateStudentAccount(
                schoolAdminPrincipal, student.getUid(), request);

        assertFalse(response.getActive());
        assertEquals(0, response.getToken());
        assertEquals(AccountStatus.DEACTIVATED, student.getAccountStatus());
        assertEquals("TRANSFERRED_SCHOOL", student.getDeactivatedReason());
        assertNotNull(student.getDeletedAt());
        assertEquals("INACTIVE", currentEnrollment.getStatus());
        assertEquals("ACTIVE", archivedEnrollment.getStatus());
        assertEquals(1_000_000, school.getUnallocatedTokenQuota());
    }

    @Test
    @DisplayName("Renewed activation before subscriptionEndDate is rejected even during Sept-Dec")
    void activateRenewedSubscription_BeforeCurrentEndDateInOctober_ThrowsInvalidRequest() {
        school.setRenewedForNextYear(true);
        school.setNextPackageType(EnterprisePackage.ENTERPRISE_MEDIUM);
        school.setSubscriptionStartDate(LocalDate.of(2026, 9, 1));
        school.setSubscriptionEndDate(LocalDate.of(2027, 5, 31));
        when(schoolRepository.findById(school.getId())).thenReturn(Optional.of(school));

        assertThrows(InvalidRequestException.class, () ->
                academicLifecycleService.activateRenewedSubscription(school.getId(), LocalDate.of(2026, 10, 15)));
    }
}
