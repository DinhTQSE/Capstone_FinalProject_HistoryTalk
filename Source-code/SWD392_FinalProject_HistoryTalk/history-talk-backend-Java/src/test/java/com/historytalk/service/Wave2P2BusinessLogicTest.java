package com.historytalk.service;

import com.historytalk.controller.school.B2bQuoteController;
import com.historytalk.dto.school.CreateSchoolAdminRequest;
import com.historytalk.dto.school.CreateSchoolRequest;
import com.historytalk.dto.school.SchoolAdminResponse;
import com.historytalk.dto.school.SchoolResponse;
import com.historytalk.dto.school.UpdateSchoolRequest;
import com.historytalk.dto.school.quote.ApproveB2bQuoteRequest;
import com.historytalk.dto.school.quote.ApproveB2bQuoteResponse;
import com.historytalk.dto.school.quote.B2bQuoteResponse;
import com.historytalk.dto.school.quote.SubmitB2bQuoteRequest;
import com.historytalk.dto.classroom.PromoteClassroomRequest;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.B2bQuoteStatus;
import com.historytalk.entity.enums.EnterprisePackage;
import com.historytalk.entity.enums.SchoolStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.school.B2bQuoteRequest;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
import com.historytalk.repository.school.B2bQuoteRequestRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.security.UserPrincipal;
import com.historytalk.service.classroom.ClassroomServiceImpl;
import com.historytalk.service.classroom.SmartClassCodeGenerator;
import com.historytalk.service.school.B2bQuoteService;
import com.historytalk.service.school.B2bQuoteServiceImpl;
import com.historytalk.service.school.SchoolManagementService;
import com.historytalk.service.school.SchoolManagementServiceImpl;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class Wave2P2BusinessLogicTest {

    @Mock private SchoolRepository schoolRepository;
    @Mock private UserRepository userRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private B2bQuoteRequestRepository quoteRequestRepository;
    @Mock private ClassroomRepository classroomRepository;
    @Mock private ClassStudentRepository classStudentRepository;
    @Mock private SmartClassCodeGenerator smartClassCodeGenerator;

    @Test
    @DisplayName("updateSchool updates trimmed details and updateSchoolStatus allows ACTIVE/SUSPENDED/INACTIVE but rejects EXPIRED")
    void updateSchoolAndStatus_SuccessAndRejectsManualExpired() {
        SchoolManagementServiceImpl service = new SchoolManagementServiceImpl(schoolRepository, userRepository, passwordEncoder);
        UUID schoolId = UUID.randomUUID();
        School school = School.builder()
                .id(schoolId)
                .name("THPT Cũ")
                .schoolCode("CU-HN")
                .contactEmail("old@cu.edu.vn")
                .packageType(EnterprisePackage.ENTERPRISE_SMALL)
                .status(SchoolStatus.ACTIVE)
                .build();

        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(schoolRepository.save(any(School.class))).thenAnswer(inv -> inv.getArgument(0));

        SchoolResponse updated = service.updateSchool(schoolId, UpdateSchoolRequest.builder()
                .name("  THPT Mới  ")
                .address("  Hà Nội ")
                .contactEmail(" NEW@CU.EDU.VN ")
                .contactPhone(" 0912345678 ")
                .build());
        assertThat(updated.getName()).isEqualTo("THPT Mới");
        assertThat(updated.getAddress()).isEqualTo("Hà Nội");
        assertThat(updated.getContactEmail()).isEqualTo("new@cu.edu.vn");
        assertThat(updated.getContactPhone()).isEqualTo("0912345678");

        SchoolResponse suspended = service.updateSchoolStatus(schoolId, SchoolStatus.SUSPENDED);
        assertThat(suspended.getStatus()).isEqualTo(SchoolStatus.SUSPENDED);

        SchoolResponse activeAgain = service.updateSchoolStatus(schoolId, SchoolStatus.ACTIVE);
        assertThat(activeAgain.getStatus()).isEqualTo(SchoolStatus.ACTIVE);

        assertThatThrownBy(() -> service.updateSchoolStatus(schoolId, SchoolStatus.EXPIRED))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("ACTIVE, SUSPENDED hoặc INACTIVE");
    }

    @Test
    @DisplayName("createSchool supports ENTERPRISE_CUSTOM with customTokenQuota and rejects missing customTokenQuota")
    void createSchool_EnterpriseCustom_ValidatesAndAppliesQuota() {
        SchoolManagementServiceImpl service = new SchoolManagementServiceImpl(schoolRepository, userRepository, passwordEncoder);

        assertThatThrownBy(() -> service.createSchool(CreateSchoolRequest.builder()
                .name("THPT Tùy Chỉnh")
                .schoolCode("TC-HN")
                .contactEmail("tc@edu.vn")
                .packageType(EnterprisePackage.ENTERPRISE_CUSTOM)
                .build()))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("quỹ token");

        when(schoolRepository.existsBySchoolCodeIgnoreCase("TC-HN")).thenReturn(false);
        when(schoolRepository.save(any(School.class))).thenAnswer(inv -> {
            School s = inv.getArgument(0);
            s.setId(UUID.randomUUID());
            return s;
        });

        SchoolResponse created = service.createSchool(CreateSchoolRequest.builder()
                .name("THPT Tùy Chỉnh")
                .schoolCode("TC-HN")
                .contactEmail("tc@edu.vn")
                .packageType(EnterprisePackage.ENTERPRISE_CUSTOM)
                .customTokenQuota(500_000_000)
                .maxStudents(800)
                .maxTeachers(30)
                .subscriptionStartDate(LocalDate.of(2026, 9, 1))
                .subscriptionEndDate(LocalDate.of(2027, 5, 31))
                .build());

        assertThat(created.getTotalSchoolTokenQuota()).isEqualTo(500_000_000);
        assertThat(created.getBaseCustomTokenQuota()).isEqualTo(500_000_000);
        assertThat(created.getMaxStudents()).isEqualTo(800);
        assertThat(created.getMaxTeachers()).isEqualTo(30);
    }

    @Test
    @DisplayName("approveQuoteAndProvisionSchool uses alternate adminEmail when provided to avoid 409 conflicts")
    void approveQuote_WithAlternateAdminEmail_UsesOverride() {
        SchoolManagementService mockSchoolMgmt = mock(SchoolManagementService.class);
        B2bQuoteServiceImpl quoteService = new B2bQuoteServiceImpl(quoteRequestRepository, schoolRepository, mockSchoolMgmt);

        UUID quoteId = UUID.randomUUID();
        UUID schoolId = UUID.randomUUID();
        B2bQuoteRequest quote = B2bQuoteRequest.builder()
                .id(quoteId)
                .quoteCode("QT-2026-0077")
                .selectedPackage(EnterprisePackage.ENTERPRISE_SMALL)
                .numberOfStudents(500)
                .numberOfTeachers(15)
                .studentDailyTokenLimit(5000)
                .teacherDailyTokenLimit(5000)
                .totalTokenPool(435_750_000L)
                .firstName("Lan")
                .lastName("Nguyễn")
                .contactEmail("customer-existing@gmail.com")
                .contactPhone("0909111222")
                .schoolName("THPT Test Override")
                .status(B2bQuoteStatus.CONTACTED)
                .build();

        School entity = School.builder()
                .id(schoolId)
                .name("THPT Test Override")
                .schoolCode("TO-HN")
                .status(SchoolStatus.ACTIVE)
                .build();

        when(quoteRequestRepository.findById(quoteId)).thenReturn(Optional.of(quote));
        when(mockSchoolMgmt.createSchool(any(CreateSchoolRequest.class))).thenReturn(
                SchoolResponse.builder().id(schoolId).name("THPT Test Override").schoolCode("TO-HN").status(SchoolStatus.ACTIVE).build());
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(entity));
        when(schoolRepository.save(any(School.class))).thenAnswer(inv -> inv.getArgument(0));
        when(mockSchoolMgmt.createSchoolAdmin(any(CreateSchoolAdminRequest.class))).thenAnswer(inv -> {
            CreateSchoolAdminRequest req = inv.getArgument(0);
            return SchoolAdminResponse.builder()
                    .uid(UUID.randomUUID())
                    .email(req.getEmail())
                    .fullName(req.getFullName())
                    .userName("to_hn_admin")
                    .role(UserRole.SCHOOL_ADMIN)
                    .build();
        });
        when(quoteRequestRepository.save(any(B2bQuoteRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        ApproveB2bQuoteResponse result = quoteService.approveQuoteAndProvisionSchool(
                quoteId,
                UUID.randomUUID(),
                ApproveB2bQuoteRequest.builder().adminEmail(" Admin.School@Edu.VN ").build());

        assertThat(result.getSchoolAdmin().getEmail()).isEqualTo("admin.school@edu.vn");
        ArgumentCaptor<CreateSchoolAdminRequest> captor = ArgumentCaptor.forClass(CreateSchoolAdminRequest.class);
        verify(mockSchoolMgmt).createSchoolAdmin(captor.capture());
        assertThat(captor.getValue().getEmail()).isEqualTo("admin.school@edu.vn");
    }

    @Test
    @DisplayName("B2bQuoteController rate limits submitQuoteRequest after 5 requests from same IP")
    void submitQuoteRequest_RateLimitedPerIp() {
        B2bQuoteService mockQuoteService = mock(B2bQuoteService.class);
        B2bQuoteController controller = new B2bQuoteController(mockQuoteService);
        HttpServletRequest httpReq = mock(HttpServletRequest.class);
        when(httpReq.getHeader("X-Forwarded-For")).thenReturn("203.0.113.10");

        when(mockQuoteService.submitQuoteRequest(any(SubmitB2bQuoteRequest.class)))
                .thenReturn(B2bQuoteResponse.builder().id(UUID.randomUUID()).quoteCode("QT-1").build());

        SubmitB2bQuoteRequest req = SubmitB2bQuoteRequest.builder().build();
        for (int i = 0; i < 5; i++) {
            ResponseEntity<?> res = controller.submitQuoteRequest(req, httpReq);
            assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        }

        ResponseEntity<?> sixth = controller.submitQuoteRequest(req, httpReq);
        assertThat(sixth.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    @DisplayName("promoteClassroom rejects academic year <= source or grade level < source")
    void promoteClassroom_RejectsSameYearAndLowerGrade() {
        ClassroomServiceImpl classroomService = new ClassroomServiceImpl(
                classroomRepository, classStudentRepository, schoolRepository, userRepository, smartClassCodeGenerator);
        UUID schoolId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UserPrincipal admin = new UserPrincipal(User.builder()
                .uid(UUID.randomUUID())
                .userName("admin")
                .email("a@b.vn")
                .password("pw")
                .role(UserRole.SCHOOL_ADMIN)
                .school(School.builder().id(schoolId).build())
                .build());

        Classroom source = Classroom.builder()
                .id(sourceId)
                .className("11A1")
                .gradeLevel(11)
                .academicYear(2026)
                .status("ARCHIVED")
                .build();
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(sourceId, schoolId)).thenReturn(Optional.of(source));

        assertThatThrownBy(() -> classroomService.promoteClassroom(
                sourceId,
                PromoteClassroomRequest.builder().className("12A1").gradeLevel(12).academicYear(2026).build(),
                admin))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Năm học của lớp mới phải lớn hơn");

        assertThatThrownBy(() -> classroomService.promoteClassroom(
                sourceId,
                PromoteClassroomRequest.builder().className("10A1").gradeLevel(10).academicYear(2027).build(),
                admin))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Khối lớp mới không được thấp hơn");
    }
}
