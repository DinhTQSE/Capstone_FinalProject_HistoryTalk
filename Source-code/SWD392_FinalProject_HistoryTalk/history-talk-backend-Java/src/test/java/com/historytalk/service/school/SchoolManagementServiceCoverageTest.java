package com.historytalk.service.school;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.school.CreateSchoolAdminRequest;
import com.historytalk.dto.school.CreateSchoolRequest;
import com.historytalk.dto.school.SchoolAdminResponse;
import com.historytalk.dto.school.SchoolResponse;
import com.historytalk.dto.school.SchoolTokenQuotaResponse;
import com.historytalk.dto.school.UpdateSchoolAdminRequest;
import com.historytalk.entity.enums.EnterprisePackage;
import com.historytalk.entity.enums.SchoolStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.school.SchoolRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SchoolManagementServiceCoverageTest {

    @Mock
    private SchoolRepository schoolRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private SchoolManagementServiceImpl service;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "packageSmallTokens", 5_000_000);
        ReflectionTestUtils.setField(service, "packageMediumTokens", 20_000_000);
        ReflectionTestUtils.setField(service, "packageLargeTokens", 50_000_000);

        when(schoolRepository.save(any(School.class))).thenAnswer(inv -> {
            School s = inv.getArgument(0);
            if (s.getId() == null) {
                s.setId(UUID.randomUUID());
            }
            return s;
        });
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getUid() == null) {
                u.setUid(UUID.randomUUID());
            }
            return u;
        });
        when(passwordEncoder.encode(anyString())).thenReturn("encoded-pwd");
    }

    // ─── createSchool branches ──────────────────────────────────────────────

    @Test
    void createSchool_invalidSubscriptionDates_throwsInvalidRequest() {
        CreateSchoolRequest req = CreateSchoolRequest.builder()
                .name("THPT Test")
                .contactEmail("a@test.edu.vn")
                .packageType(EnterprisePackage.ENTERPRISE_LARGE)
                .subscriptionStartDate(LocalDate.of(2026, 9, 1))
                .subscriptionEndDate(LocalDate.of(2026, 9, 1))
                .build();

        assertThatThrownBy(() -> service.createSchool(req))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void createSchool_customSchoolCodeValidationAndSuccess() {
        CreateSchoolRequest invalidCode = CreateSchoolRequest.builder()
                .name("THPT Test")
                .schoolCode("!")
                .contactEmail("a@test.edu.vn")
                .packageType(EnterprisePackage.ENTERPRISE_LARGE)
                .build();
        assertThatThrownBy(() -> service.createSchool(invalidCode))
                .isInstanceOf(InvalidRequestException.class);

        when(schoolRepository.existsBySchoolCodeIgnoreCase("DUP_CODE")).thenReturn(true);
        CreateSchoolRequest dupCode = CreateSchoolRequest.builder()
                .name("THPT Test")
                .schoolCode("dup_code")
                .contactEmail("a@test.edu.vn")
                .packageType(EnterprisePackage.ENTERPRISE_LARGE)
                .build();
        assertThatThrownBy(() -> service.createSchool(dupCode))
                .isInstanceOf(DataConflictException.class);

        when(schoolRepository.existsBySchoolCodeIgnoreCase("MY-SCHOOL")).thenReturn(false);
        CreateSchoolRequest valid = CreateSchoolRequest.builder()
                .name("  THPT Custom  ")
                .schoolCode(" my-school ")
                .address("  123 Street  ")
                .contactEmail(" ADMIN@SCHOOL.VN ")
                .contactPhone(" 0901234567 ")
                .packageType(EnterprisePackage.ENTERPRISE_LARGE)
                .subscriptionStartDate(LocalDate.of(2026, 9, 1))
                .subscriptionEndDate(LocalDate.of(2027, 5, 31))
                .build();

        SchoolResponse resp = service.createSchool(valid);

        assertThat(resp.getSchoolCode()).isEqualTo("MY-SCHOOL");
        assertThat(resp.getTotalSchoolTokenQuota()).isEqualTo(50_000_000);
        assertThat(resp.getContactEmail()).isEqualTo("admin@school.vn");
        assertThat(resp.getContactPhone()).isEqualTo("0901234567");
    }

    @Test
    void createSchool_acronymAndLocationFallbacksAndCustomOrNullPackage() {
        // Null address + single-letter name + ENTERPRISE_CUSTOM requires customTokenQuota > 0
        CreateSchoolRequest r1Invalid = CreateSchoolRequest.builder()
                .name("A")
                .address(null)
                .contactEmail("a@e.vn")
                .packageType(EnterprisePackage.ENTERPRISE_CUSTOM)
                .build();
        assertThatThrownBy(() -> service.createSchool(r1Invalid))
                .isInstanceOf(InvalidRequestException.class);

        CreateSchoolRequest r1 = CreateSchoolRequest.builder()
                .name("A")
                .address(null)
                .contactEmail("a@e.vn")
                .packageType(EnterprisePackage.ENTERPRISE_CUSTOM)
                .customTokenQuota(25_000_000)
                .build();
        SchoolResponse resp1 = service.createSchool(r1);
        assertThat(resp1.getSchoolCode()).isEqualTo("ASC");
        assertThat(resp1.getTotalSchoolTokenQuota()).isEqualTo(25_000_000);

        // Province alias in earlier segment (not last segment) + null packageType
        CreateSchoolRequest r2 = CreateSchoolRequest.builder()
                .name("Trường THPT Nguyễn Du")
                .address("Quận 1, TP Hồ Chí Minh, Việt Nam")
                .contactEmail("b@e.vn")
                .packageType(null)
                .build();
        SchoolResponse resp2 = service.createSchool(r2);
        assertThat(resp2.getSchoolCode()).isEqualTo("ND-HCM");
        assertThat(resp2.getTotalSchoolTokenQuota()).isEqualTo(0);

        // Unknown location with non-stop-words + stop-word-only school name
        CreateSchoolRequest r3 = CreateSchoolRequest.builder()
                .name("Trường THPT")
                .address("Phường 1, Đảo Phú Quốc")
                .contactEmail("c@e.vn")
                .packageType(EnterprisePackage.ENTERPRISE_SMALL)
                .build();
        SchoolResponse resp3 = service.createSchool(r3);
        assertThat(resp3.getSchoolCode()).isEqualTo("TT-DPQ");

        // Short location fallback (< 2 chars after stop words) + long name > 15 chars
        CreateSchoolRequest r4 = CreateSchoolRequest.builder()
                .name("Alpha Beta Gamma Delta Epsilon Zeta Eta Theta Iota Kappa Lambda Mu Nu Xi Omicron Pi Rho")
                .address("Xã Abc")
                .contactEmail("d@e.vn")
                .packageType(EnterprisePackage.ENTERPRISE_SMALL)
                .build();
        SchoolResponse resp4 = service.createSchool(r4);
        assertThat(resp4.getSchoolCode()).startsWith("ABGDE");
    }

    // ─── getSchoolById, acceptLocalHistoryPolicy, getSchools ────────────────

    @Test
    void getSchoolById_foundAndNotFound() {
        UUID id = UUID.randomUUID();
        School school = School.builder().id(id).name("THPT A").schoolCode("A").status(SchoolStatus.ACTIVE).build();
        when(schoolRepository.findById(id)).thenReturn(Optional.of(school));

        SchoolResponse resp = service.getSchoolById(id);
        assertThat(resp.getId()).isEqualTo(id);

        UUID missing = UUID.randomUUID();
        when(schoolRepository.findById(missing)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getSchoolById(missing))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void acceptLocalHistoryPolicy_notFound_throwsResourceNotFound() {
        UUID missing = UUID.randomUUID();
        when(schoolRepository.findById(missing)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.acceptLocalHistoryPolicy(missing, UUID.randomUUID()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getSchools_blankSearch_callsFindAll() {
        Pageable pageable = PageRequest.of(0, 10);
        School s = School.builder().id(UUID.randomUUID()).name("THPT X").schoolCode("X").build();
        when(schoolRepository.findAll(pageable)).thenReturn(new PageImpl<>(List.of(s), pageable, 1));

        PaginatedResponse<SchoolResponse> res = service.getSchools("   ", pageable);

        assertThat(res.getContent()).hasSize(1);
        assertThat(res.getCurrentPage()).isEqualTo(1);
    }

    // ─── createSchoolAdmin ──────────────────────────────────────────────────

    @Test
    void createSchoolAdmin_errorsAndSuccessWithUsernameCollision() {
        UUID schoolId = UUID.randomUUID();
        CreateSchoolAdminRequest req = CreateSchoolAdminRequest.builder()
                .schoolId(schoolId)
                .fullName("  Nguyen Admin  ")
                .email(" ADMIN@CVA.VN ")
                .phoneNumber(" 0901 ")
                .build();

        // School not found
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.createSchoolAdmin(req))
                .isInstanceOf(ResourceNotFoundException.class);

        School school = School.builder().id(schoolId).name("THPT CVA").schoolCode("CVA").build();
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));

        // Duplicate email
        when(userRepository.existsByEmailIgnoreCase("admin@cva.vn")).thenReturn(true);
        assertThatThrownBy(() -> service.createSchoolAdmin(req))
                .isInstanceOf(DataConflictException.class);

        // Success with username collision cva_admin -> cva_admin_1
        when(userRepository.existsByEmailIgnoreCase("admin@cva.vn")).thenReturn(false);
        when(userRepository.existsByUserNameIgnoreCase("cva_admin")).thenReturn(true);
        when(userRepository.existsByUserNameIgnoreCase("cva_admin_1")).thenReturn(false);

        SchoolAdminResponse resp = service.createSchoolAdmin(req);

        assertThat(resp.getUserName()).isEqualTo("cva_admin_1");
        assertThat(resp.getEmail()).isEqualTo("admin@cva.vn");
        assertThat(resp.getInitialPassword()).startsWith("Ht@").hasSize(10);
        assertThat(resp.getSchoolId()).isEqualTo(schoolId);
        assertThat(resp.getActive()).isTrue();
    }

    // ─── getSchoolAdmins, updateSchoolAdmin, status, delete, reset, quota ───

    @Test
    void getSchoolAdmins_schoolNotFound_throwsResourceNotFound() {
        UUID schoolId = UUID.randomUUID();
        when(schoolRepository.existsById(schoolId)).thenReturn(false);

        assertThatThrownBy(() -> service.getSchoolAdmins(schoolId, null, null, PageRequest.of(0, 10)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void updateSchoolAdmin_notFoundWrongRoleAndEmailConflict() {
        UUID id = UUID.randomUUID();
        UpdateSchoolAdminRequest req = UpdateSchoolAdminRequest.builder()
                .fullName("Name").email("new@e.vn").build();

        when(userRepository.findById(id)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateSchoolAdmin(id, req))
                .isInstanceOf(ResourceNotFoundException.class);

        User teacher = User.builder().uid(id).role(UserRole.TEACHER).build();
        when(userRepository.findById(id)).thenReturn(Optional.of(teacher));
        assertThatThrownBy(() -> service.updateSchoolAdmin(id, req))
                .isInstanceOf(ResourceNotFoundException.class);

        User admin = User.builder().uid(id).role(UserRole.SCHOOL_ADMIN).email("old@e.vn").build();
        when(userRepository.findById(id)).thenReturn(Optional.of(admin));
        when(userRepository.existsByEmailIgnoreCaseAndUidNot("new@e.vn", id)).thenReturn(true);
        assertThatThrownBy(() -> service.updateSchoolAdmin(id, req))
                .isInstanceOf(DataConflictException.class);
    }

    @Test
    void updateSchoolAdminStatus_activateAndErrorBranches() {
        UUID id = UUID.randomUUID();
        when(userRepository.findById(id)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.updateSchoolAdminStatus(id, true))
                .isInstanceOf(ResourceNotFoundException.class);

        User customer = User.builder().uid(id).role(UserRole.CUSTOMER).build();
        when(userRepository.findById(id)).thenReturn(Optional.of(customer));
        assertThatThrownBy(() -> service.updateSchoolAdminStatus(id, true))
                .isInstanceOf(ResourceNotFoundException.class);

        User deactivatedAdmin = User.builder().uid(id).userName("adm").role(UserRole.SCHOOL_ADMIN)
                .deletedAt(LocalDateTime.now(ZoneOffset.UTC)).build();
        when(userRepository.findById(id)).thenReturn(Optional.of(deactivatedAdmin));

        SchoolAdminResponse resp = service.updateSchoolAdminStatus(id, true);
        assertThat(resp.getActive()).isTrue();
        assertThat(deactivatedAdmin.getDeletedAt()).isNull();
    }

    @Test
    void deleteAndResetPassword_notFoundAndWrongRole() {
        UUID id = UUID.randomUUID();
        when(userRepository.findById(id)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.deleteSchoolAdmin(id)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.resetSchoolAdminPassword(id)).isInstanceOf(ResourceNotFoundException.class);

        User nonAdmin = User.builder().uid(id).role(UserRole.TEACHER).build();
        when(userRepository.findById(id)).thenReturn(Optional.of(nonAdmin));
        assertThatThrownBy(() -> service.deleteSchoolAdmin(id)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.resetSchoolAdminPassword(id)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getSchoolTokenQuota_notFoundAndNullQuotas() {
        UUID missing = UUID.randomUUID();
        when(schoolRepository.findById(missing)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getSchoolTokenQuota(missing))
                .isInstanceOf(ResourceNotFoundException.class);

        UUID id = UUID.randomUUID();
        School emptyQuotaSchool = School.builder()
                .id(id).name("THPT Zero").schoolCode("ZR")
                .totalSchoolTokenQuota(null).unallocatedTokenQuota(null).build();
        when(schoolRepository.findById(id)).thenReturn(Optional.of(emptyQuotaSchool));

        SchoolTokenQuotaResponse resp = service.getSchoolTokenQuota(id);
        assertThat(resp.getTotalSchoolTokenQuota()).isEqualTo(0L);
        assertThat(resp.getAllocatedTokenQuota()).isEqualTo(0L);
        assertThat(resp.getUsagePercentage()).isEqualTo(0.0);
    }
}
