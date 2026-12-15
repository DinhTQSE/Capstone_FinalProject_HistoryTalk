package com.historytalk.service.school.token;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.school.CreateTokenBoostRequestDto;
import com.historytalk.dto.school.ReviewTokenBoostRequestDto;
import com.historytalk.dto.school.TeacherGrantStudentTokenRequest;
import com.historytalk.dto.school.TokenBoostRequestResponse;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.EnterprisePackage;
import com.historytalk.entity.enums.TokenBoostRequestStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.school.School;
import com.historytalk.entity.school.TokenBoostRequest;
import com.historytalk.entity.user.User;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.exception.UnauthorizedException;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.repository.school.TokenBoostRequestRepository;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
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
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TokenBoostRequestServiceCoverageTest {

    @Mock
    private TokenBoostRequestRepository tokenBoostRequestRepository;

    @Mock
    private ClassStudentRepository classStudentRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private SchoolRepository schoolRepository;

    @Mock
    private ClassroomRepository classroomRepository;

    @InjectMocks
    private TokenBoostRequestServiceImpl service;

    private School school;
    private School otherSchool;
    private User schoolAdmin;
    private User teacher;
    private User otherTeacher;
    private User student;
    private User otherStudent;
    private User customer;
    private Classroom classroom;
    private UserPrincipal adminPrincipal;
    private UserPrincipal teacherPrincipal;
    private UserPrincipal otherTeacherPrincipal;
    private UserPrincipal studentPrincipal;
    private UserPrincipal otherStudentPrincipal;
    private UserPrincipal customerPrincipal;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "classroomRepository", classroomRepository);

        school = School.builder()
                .id(UUID.randomUUID())
                .name("THPT Chu Van An")
                .schoolCode("CVA")
                .packageType(EnterprisePackage.ENTERPRISE_SMALL)
                .totalSchoolTokenQuota(5_000_000)
                .unallocatedTokenQuota(50_000)
                .defaultDailyStudentQuota(1_000)
                .defaultDailyTeacherQuota(10_000)
                .build();

        otherSchool = School.builder()
                .id(UUID.randomUUID())
                .name("THPT Khac")
                .schoolCode("KHC")
                .build();

        schoolAdmin = User.builder()
                .uid(UUID.randomUUID())
                .userName("cva_admin")
                .fullName("Admin CVA")
                .email("admin@cva.edu.vn")
                .role(UserRole.SCHOOL_ADMIN)
                .school(school)
                .build();

        teacher = User.builder()
                .uid(UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff"))
                .userName("cva_gv_01")
                .fullName("Nguyen Thi Mai")
                .email("mai@cva.edu.vn")
                .role(UserRole.TEACHER)
                .school(school)
                .token(10_000)
                .dailyTokensUsed(0)
                .dailyBonusTokens(0)
                .lastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC))
                .build();

        otherTeacher = User.builder()
                .uid(UUID.randomUUID())
                .userName("cva_gv_02")
                .fullName("Tran Van Hung")
                .email("hung@cva.edu.vn")
                .role(UserRole.TEACHER)
                .school(school)
                .build();

        student = User.builder()
                .uid(UUID.fromString("00000000-0000-0000-0000-000000000001"))
                .userName("cva_hs_01")
                .studentCode("HS001")
                .fullName("Tran Quoc Dinh")
                .email("dinh@cva.edu.vn")
                .role(UserRole.SCHOOL_STUDENT)
                .school(school)
                .token(0)
                .dailyTokensUsed(1_000)
                .dailyBonusTokens(0)
                .lastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC))
                .build();

        otherStudent = User.builder()
                .uid(UUID.randomUUID())
                .userName("cva_hs_02")
                .studentCode("HS002")
                .fullName("Le Minh")
                .email("minh@cva.edu.vn")
                .role(UserRole.SCHOOL_STUDENT)
                .school(school)
                .build();

        customer = User.builder()
                .uid(UUID.randomUUID())
                .userName("cust01")
                .fullName("Customer")
                .email("cust@example.com")
                .role(UserRole.CUSTOMER)
                .build();

        classroom = Classroom.builder()
                .id(UUID.randomUUID())
                .className("10A1")
                .classCode("CVA-10A1")
                .school(school)
                .teacher(teacher)
                .status("ACTIVE")
                .build();

        adminPrincipal = new UserPrincipal(schoolAdmin);
        teacherPrincipal = new UserPrincipal(teacher);
        otherTeacherPrincipal = new UserPrincipal(otherTeacher);
        studentPrincipal = new UserPrincipal(student);
        otherStudentPrincipal = new UserPrincipal(otherStudent);
        customerPrincipal = new UserPrincipal(customer);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    // ─── createBoostRequest error & resolvePrincipal branches ───────────────

    @Test
    void createBoostRequest_studentNotFound_throwsResourceNotFound() {
        when(userRepository.findByIdForUpdate(student.getUid())).thenReturn(Optional.empty());
        CreateTokenBoostRequestDto dto = CreateTokenBoostRequestDto.builder()
                .requestedTokens(500).reason("Need tokens").build();

        assertThatThrownBy(() -> service.createBoostRequest(studentPrincipal, dto))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void createBoostRequest_nonStudentOrNoSchool_throwsAccessDenied() {
        when(userRepository.findByIdForUpdate(customer.getUid())).thenReturn(Optional.of(customer));
        CreateTokenBoostRequestDto dto = CreateTokenBoostRequestDto.builder()
                .requestedTokens(500).reason("Need tokens").build();

        assertThatThrownBy(() -> service.createBoostRequest(customerPrincipal, dto))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void createBoostRequest_noActiveClassroom_throwsInvalidRequest() {
        when(userRepository.findByIdForUpdate(student.getUid())).thenReturn(Optional.of(student));
        when(classStudentRepository.findActiveClassroomsByStudentUid(student.getUid())).thenReturn(List.of());
        CreateTokenBoostRequestDto dto = CreateTokenBoostRequestDto.builder()
                .requestedTokens(500).reason("Need tokens").build();

        assertThatThrownBy(() -> service.createBoostRequest(studentPrincipal, dto))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void createBoostRequest_nullPrincipalUnauthenticated_throwsUnauthorized() {
        SecurityContextHolder.clearContext();
        CreateTokenBoostRequestDto dto = CreateTokenBoostRequestDto.builder()
                .requestedTokens(500).reason("Need tokens").build();

        assertThatThrownBy(() -> service.createBoostRequest(null, dto))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void createBoostRequest_nullPrincipalResolvedFromSecurityContext_userNotFound_throwsUnauthorized() {
        UUID missingUid = UUID.randomUUID();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(missingUid.toString(), null));
        when(userRepository.findById(missingUid)).thenReturn(Optional.empty());

        CreateTokenBoostRequestDto dto = CreateTokenBoostRequestDto.builder()
                .requestedTokens(500).reason("Need tokens").build();

        assertThatThrownBy(() -> service.createBoostRequest(null, dto))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void createBoostRequest_nullPrincipalResolvedFromSecurityContext_success() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(student.getUid().toString(), null));
        when(userRepository.findById(student.getUid())).thenReturn(Optional.of(student));
        when(userRepository.findByIdForUpdate(student.getUid())).thenReturn(Optional.of(student));
        when(classStudentRepository.findActiveClassroomsByStudentUid(student.getUid())).thenReturn(List.of(classroom));
        when(tokenBoostRequestRepository.existsByStudent_UidAndRequestDateAndStatusIn(
                eq(student.getUid()), eq(TokenDay.today()), anyCollection())).thenReturn(false);
        when(tokenBoostRequestRepository.save(any(TokenBoostRequest.class))).thenAnswer(inv -> {
            TokenBoostRequest r = inv.getArgument(0);
            r.setId(UUID.randomUUID());
            return r;
        });

        CreateTokenBoostRequestDto dto = CreateTokenBoostRequestDto.builder()
                .requestedTokens(500).reason("  Need tokens  ").build();

        TokenBoostRequestResponse resp = service.createBoostRequest(null, dto);

        assertThat(resp.getId()).isNotNull();
        assertThat(resp.getReason()).isEqualTo("Need tokens");
    }

    // ─── createTeacherAdminTicket ───────────────────────────────────────────

    @Test
    void createTeacherAdminTicket_teacherNotFound_throwsResourceNotFound() {
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.empty());
        CreateTokenBoostRequestDto dto = CreateTokenBoostRequestDto.builder()
                .requestedTokens(5000).reason("Need more").build();

        assertThatThrownBy(() -> service.createTeacherAdminTicket(teacherPrincipal, dto))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void createTeacherAdminTicket_nonTeacher_throwsAccessDenied() {
        when(userRepository.findById(student.getUid())).thenReturn(Optional.of(student));
        CreateTokenBoostRequestDto dto = CreateTokenBoostRequestDto.builder()
                .requestedTokens(5000).reason("Need more").build();

        assertThatThrownBy(() -> service.createTeacherAdminTicket(studentPrincipal, dto))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void createTeacherAdminTicket_forSelfWithClassroomId_success() {
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroom.getId(), school.getId()))
                .thenReturn(Optional.of(classroom));
        when(tokenBoostRequestRepository.save(any(TokenBoostRequest.class))).thenAnswer(inv -> {
            TokenBoostRequest r = inv.getArgument(0);
            r.setId(UUID.randomUUID());
            return r;
        });

        CreateTokenBoostRequestDto dto = CreateTokenBoostRequestDto.builder()
                .requestedTokens(5000)
                .reason("  Teacher needs daily quota boost  ")
                .classroomId(classroom.getId())
                .build();

        TokenBoostRequestResponse resp = service.createTeacherAdminTicket(teacherPrincipal, dto);

        assertThat(resp.getStatus()).isEqualTo(TokenBoostRequestStatus.PENDING_ADMIN);
        assertThat(resp.getRequesterRole()).isEqualTo(UserRole.TEACHER);
        assertThat(resp.getStudentUid()).isEqualTo(teacher.getUid());
        assertThat(resp.getClassroomId()).isEqualTo(classroom.getId());
    }

    @Test
    void createTeacherAdminTicket_classroomIdNotFound_throwsResourceNotFound() {
        UUID badClassId = UUID.randomUUID();
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(badClassId, school.getId()))
                .thenReturn(Optional.empty());

        CreateTokenBoostRequestDto dto = CreateTokenBoostRequestDto.builder()
                .requestedTokens(5000).reason("Need more").classroomId(badClassId).build();

        assertThatThrownBy(() -> service.createTeacherAdminTicket(teacherPrincipal, dto))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void createTeacherAdminTicket_forStudentInActiveClass_success() {
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(userRepository.findById(student.getUid())).thenReturn(Optional.of(student));
        when(classStudentRepository.findActiveClassroomsByStudentUid(student.getUid()))
                .thenReturn(List.of(classroom));
        when(tokenBoostRequestRepository.save(any(TokenBoostRequest.class))).thenAnswer(inv -> {
            TokenBoostRequest r = inv.getArgument(0);
            r.setId(UUID.randomUUID());
            return r;
        });

        CreateTokenBoostRequestDto dto = CreateTokenBoostRequestDto.builder()
                .requestedTokens(2000).reason("For student").studentId(student.getUid()).build();

        TokenBoostRequestResponse resp = service.createTeacherAdminTicket(teacherPrincipal, dto);

        assertThat(resp.getStudentUid()).isEqualTo(student.getUid());
        assertThat(resp.getClassroomId()).isEqualTo(classroom.getId());
        assertThat(resp.getStatus()).isEqualTo(TokenBoostRequestStatus.PENDING_ADMIN);
    }

    @Test
    void createTeacherAdminTicket_studentNotFound_throwsResourceNotFound() {
        UUID missingStudentId = UUID.randomUUID();
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(userRepository.findById(missingStudentId)).thenReturn(Optional.empty());

        CreateTokenBoostRequestDto dto = CreateTokenBoostRequestDto.builder()
                .requestedTokens(2000).reason("For student").studentId(missingStudentId).build();

        assertThatThrownBy(() -> service.createTeacherAdminTicket(teacherPrincipal, dto))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void createTeacherAdminTicket_studentFromOtherSchool_throwsInvalidRequest() {
        User foreignStudent = User.builder()
                .uid(UUID.randomUUID())
                .role(UserRole.SCHOOL_STUDENT)
                .school(otherSchool)
                .build();
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(userRepository.findById(foreignStudent.getUid())).thenReturn(Optional.of(foreignStudent));

        CreateTokenBoostRequestDto dto = CreateTokenBoostRequestDto.builder()
                .requestedTokens(2000).reason("For student").studentId(foreignStudent.getUid()).build();

        assertThatThrownBy(() -> service.createTeacherAdminTicket(teacherPrincipal, dto))
                .isInstanceOf(InvalidRequestException.class);
    }

    // ─── grantTokensFromTeacherToStudent ────────────────────────────────────

    @Test
    void grantTokensFromTeacherToStudent_teacherNotFound_throwsResourceNotFound() {
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.empty());
        TeacherGrantStudentTokenRequest req = TeacherGrantStudentTokenRequest.builder().tokens(500).build();

        assertThatThrownBy(() -> service.grantTokensFromTeacherToStudent(teacherPrincipal, student.getUid(), req))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void grantTokensFromTeacherToStudent_nonTeacher_throwsAccessDenied() {
        when(userRepository.findById(student.getUid())).thenReturn(Optional.of(student));
        TeacherGrantStudentTokenRequest req = TeacherGrantStudentTokenRequest.builder().tokens(500).build();

        assertThatThrownBy(() -> service.grantTokensFromTeacherToStudent(studentPrincipal, otherStudent.getUid(), req))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void grantTokensFromTeacherToStudent_studentNotFound_throwsResourceNotFound() {
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(userRepository.findById(student.getUid())).thenReturn(Optional.empty());
        TeacherGrantStudentTokenRequest req = TeacherGrantStudentTokenRequest.builder().tokens(500).build();

        assertThatThrownBy(() -> service.grantTokensFromTeacherToStudent(teacherPrincipal, student.getUid(), req))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void grantTokensFromTeacherToStudent_studentWrongSchool_throwsAccessDenied() {
        User foreignStudent = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_STUDENT).school(otherSchool).build();
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(userRepository.findById(foreignStudent.getUid())).thenReturn(Optional.of(foreignStudent));
        TeacherGrantStudentTokenRequest req = TeacherGrantStudentTokenRequest.builder().tokens(500).build();

        assertThatThrownBy(() -> service.grantTokensFromTeacherToStudent(teacherPrincipal, foreignStudent.getUid(), req))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void grantTokensFromTeacherToStudent_notStudentsClassTeacher_throwsAccessDenied() {
        when(userRepository.findById(otherTeacher.getUid())).thenReturn(Optional.of(otherTeacher));
        when(userRepository.findById(student.getUid())).thenReturn(Optional.of(student));
        when(classStudentRepository.findActiveClassroomsByStudentUid(student.getUid())).thenReturn(List.of(classroom));
        TeacherGrantStudentTokenRequest req = TeacherGrantStudentTokenRequest.builder().tokens(500).build();

        assertThatThrownBy(() -> service.grantTokensFromTeacherToStudent(otherTeacherPrincipal, student.getUid(), req))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void grantTokensFromTeacherToStudent_schoolPoolInsufficient_throwsInvalidRequest() {
        school.setUnallocatedTokenQuota(100);
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(userRepository.findById(student.getUid())).thenReturn(Optional.of(student));
        when(classStudentRepository.findActiveClassroomsByStudentUid(student.getUid())).thenReturn(List.of(classroom));
        TeacherGrantStudentTokenRequest req = TeacherGrantStudentTokenRequest.builder().tokens(500).build();

        assertThatThrownBy(() -> service.grantTokensFromTeacherToStudent(teacherPrincipal, student.getUid(), req))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void grantTokensFromTeacherToStudent_blankReasonAndNewDayResetAndMirrorsManagedUsers() {
        // Teacher UID > Student UID so the compareTo > 0 lock order branch is exercised
        User managedTeacher = User.builder()
                .uid(teacher.getUid()).userName(teacher.getUserName()).role(UserRole.TEACHER).school(school)
                .dailyTokensUsed(9000).dailyBonusTokens(500)
                .lastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC).minusDays(2))
                .build();
        User managedStudent = User.builder()
                .uid(student.getUid()).userName(student.getUserName()).role(UserRole.SCHOOL_STUDENT).school(school)
                .dailyTokensUsed(1000).dailyBonusTokens(200)
                .lastTokenResetAt(LocalDateTime.now(ZoneOffset.UTC).minusDays(2))
                .build();

        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(userRepository.findById(student.getUid())).thenReturn(Optional.of(student));
        when(userRepository.findByIdForUpdate(teacher.getUid())).thenReturn(Optional.of(managedTeacher));
        when(userRepository.findByIdForUpdate(student.getUid())).thenReturn(Optional.of(managedStudent));
        when(classStudentRepository.findActiveClassroomsByStudentUid(student.getUid())).thenReturn(List.of(classroom));
        when(tokenBoostRequestRepository.save(any(TokenBoostRequest.class))).thenAnswer(inv -> {
            TokenBoostRequest r = inv.getArgument(0);
            r.setId(UUID.randomUUID());
            return r;
        });

        TeacherGrantStudentTokenRequest req = TeacherGrantStudentTokenRequest.builder()
                .tokens(500).reason("   ").build();

        TokenBoostRequestResponse resp = service.grantTokensFromTeacherToStudent(teacherPrincipal, student.getUid(), req);

        assertThat(resp.getStatus()).isEqualTo(TokenBoostRequestStatus.APPROVED);
        assertThat(resp.getReason()).contains("Giáo viên cấp trực tiếp");
        // Both teacher and student rolled over to a new day before transfer, and fields mirrored
        assertThat(teacher.getDailyTokensUsed()).isEqualTo(500);
        assertThat(student.getDailyTokensUsed()).isEqualTo(0);
        assertThat(student.getDailyBonusTokens()).isEqualTo(500);
    }

    // ─── getStudentBoostRequests & getBoostRequestsForReviewer ──────────────

    @Test
    void getStudentBoostRequests_returnsMappedList() {
        TokenBoostRequest req = TokenBoostRequest.builder()
                .id(UUID.randomUUID()).school(school).classroom(classroom)
                .student(student).requester(student).requesterRole(UserRole.SCHOOL_STUDENT)
                .requestedTokens(500).status(TokenBoostRequestStatus.PENDING)
                .requestDate(LocalDate.now(ZoneOffset.UTC)).build();
        when(tokenBoostRequestRepository.findByStudent_UidOrderByCreatedAtDesc(student.getUid()))
                .thenReturn(List.of(req));

        List<TokenBoostRequestResponse> result = service.getStudentBoostRequests(studentPrincipal);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getStudentCode()).isEqualTo("HS001");
    }

    @Test
    void getBoostRequestsForReviewer_asTeacher_returnsPaginated() {
        Pageable pageable = PageRequest.of(0, 10);
        TokenBoostRequest req = TokenBoostRequest.builder()
                .id(UUID.randomUUID()).school(school).classroom(classroom)
                .student(student).requester(student).requestedTokens(500)
                .status(TokenBoostRequestStatus.PENDING).build();
        when(tokenBoostRequestRepository.findByTeacherUidAndStatus(teacher.getUid(), TokenBoostRequestStatus.PENDING, pageable))
                .thenReturn(new PageImpl<>(List.of(req), pageable, 1));

        PaginatedResponse<TokenBoostRequestResponse> res = service.getBoostRequestsForReviewer(
                teacherPrincipal, TokenBoostRequestStatus.PENDING, pageable);

        assertThat(res.getContent()).hasSize(1);
        assertThat(res.getCurrentPage()).isEqualTo(1);
    }

    @Test
    void getBoostRequestsForReviewer_asSchoolAdmin_returnsPaginated() {
        Pageable pageable = PageRequest.of(0, 10);
        TokenBoostRequest req = TokenBoostRequest.builder()
                .id(UUID.randomUUID()).school(school).student(student)
                .requestedTokens(500).status(TokenBoostRequestStatus.PENDING_ADMIN).build();
        when(tokenBoostRequestRepository.findBySchoolIdAndStatus(school.getId(), TokenBoostRequestStatus.PENDING_ADMIN, pageable))
                .thenReturn(new PageImpl<>(List.of(req), pageable, 1));

        PaginatedResponse<TokenBoostRequestResponse> res = service.getBoostRequestsForReviewer(
                adminPrincipal, TokenBoostRequestStatus.PENDING_ADMIN, pageable);

        assertThat(res.getContent()).hasSize(1);
        assertThat(res.getTotalElements()).isEqualTo(1);
    }

    @Test
    void getBoostRequestsForReviewer_asSchoolAdminWithoutSchool_throwsAccessDenied() {
        User orphanAdmin = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_ADMIN).school(null).build();
        UserPrincipal orphanPrincipal = new UserPrincipal(orphanAdmin);

        assertThatThrownBy(() -> service.getBoostRequestsForReviewer(orphanPrincipal, null, PageRequest.of(0, 10)))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void getBoostRequestsForReviewer_asStudent_filtersByStatus() {
        TokenBoostRequest pending = TokenBoostRequest.builder()
                .id(UUID.randomUUID()).school(school).student(student)
                .requestedTokens(500).status(TokenBoostRequestStatus.PENDING).build();
        TokenBoostRequest approved = TokenBoostRequest.builder()
                .id(UUID.randomUUID()).school(school).student(student)
                .requestedTokens(300).status(TokenBoostRequestStatus.APPROVED).build();
        when(tokenBoostRequestRepository.findByStudent_UidOrderByCreatedAtDesc(student.getUid()))
                .thenReturn(List.of(pending, approved));

        PaginatedResponse<TokenBoostRequestResponse> filtered = service.getBoostRequestsForReviewer(
                studentPrincipal, TokenBoostRequestStatus.APPROVED, PageRequest.of(0, 10));
        assertThat(filtered.getContent()).hasSize(1);
        assertThat(filtered.getContent().get(0).getStatus()).isEqualTo(TokenBoostRequestStatus.APPROVED);

        PaginatedResponse<TokenBoostRequestResponse> all = service.getBoostRequestsForReviewer(
                studentPrincipal, null, PageRequest.of(0, 10));
        assertThat(all.getContent()).hasSize(2);
    }

    @Test
    void getBoostRequestsForReviewer_asCustomer_throwsAccessDenied() {
        assertThatThrownBy(() -> service.getBoostRequestsForReviewer(customerPrincipal, null, PageRequest.of(0, 10)))
                .isInstanceOf(AccessDeniedException.class);
    }

    // ─── getBoostRequestById ────────────────────────────────────────────────

    @Test
    void getBoostRequestById_notFound_throwsResourceNotFound() {
        UUID id = UUID.randomUUID();
        when(tokenBoostRequestRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getBoostRequestById(adminPrincipal, id))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getBoostRequestById_differentSchool_throwsAccessDenied() {
        UUID id = UUID.randomUUID();
        TokenBoostRequest req = TokenBoostRequest.builder().id(id).school(otherSchool).student(student).build();
        when(tokenBoostRequestRepository.findById(id)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.getBoostRequestById(adminPrincipal, id))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void getBoostRequestById_studentAccessOwnAndOtherDenied() {
        UUID id = UUID.randomUUID();
        TokenBoostRequest req = TokenBoostRequest.builder()
                .id(id).school(school).classroom(classroom).student(student).requester(student)
                .status(TokenBoostRequestStatus.PENDING).build();
        when(tokenBoostRequestRepository.findById(id)).thenReturn(Optional.of(req));

        assertThat(service.getBoostRequestById(studentPrincipal, id).getId()).isEqualTo(id);
        assertThatThrownBy(() -> service.getBoostRequestById(otherStudentPrincipal, id))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void getBoostRequestById_teacherAccessOwnClassOrRequesterAndOtherDenied() {
        UUID id = UUID.randomUUID();
        TokenBoostRequest req = TokenBoostRequest.builder()
                .id(id).school(school).classroom(classroom).student(student).requester(student)
                .status(TokenBoostRequestStatus.PENDING).build();
        when(tokenBoostRequestRepository.findById(id)).thenReturn(Optional.of(req));

        assertThat(service.getBoostRequestById(teacherPrincipal, id).getId()).isEqualTo(id);
        assertThat(service.getBoostRequestById(adminPrincipal, id).getId()).isEqualTo(id);
        assertThatThrownBy(() -> service.getBoostRequestById(otherTeacherPrincipal, id))
                .isInstanceOf(AccessDeniedException.class);
    }

    // ─── reviewBoostRequest additional branches ─────────────────────────────

    @Test
    void reviewBoostRequest_reviewerNotFound_throwsResourceNotFound() {
        UUID reqId = UUID.randomUUID();
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.reviewBoostRequest(teacherPrincipal, reqId,
                ReviewTokenBoostRequestDto.builder().action("APPROVE").build()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void reviewBoostRequest_requestNotFound_throwsResourceNotFound() {
        UUID reqId = UUID.randomUUID();
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(tokenBoostRequestRepository.findByIdForUpdate(reqId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.reviewBoostRequest(teacherPrincipal, reqId,
                ReviewTokenBoostRequestDto.builder().action("APPROVE").build()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void reviewBoostRequest_differentSchool_throwsAccessDenied() {
        UUID reqId = UUID.randomUUID();
        TokenBoostRequest req = TokenBoostRequest.builder().id(reqId).school(otherSchool).build();
        when(userRepository.findById(adminPrincipal.getUid() != null ? UUID.fromString(adminPrincipal.getUid()) : null))
                .thenReturn(Optional.of(schoolAdmin));
        when(tokenBoostRequestRepository.findByIdForUpdate(reqId)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.reviewBoostRequest(adminPrincipal, reqId,
                ReviewTokenBoostRequestDto.builder().action("APPROVE").build()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void reviewBoostRequest_teacherAlreadyProcessed_throwsDataConflict() {
        UUID reqId = UUID.randomUUID();
        TokenBoostRequest req = TokenBoostRequest.builder()
                .id(reqId).school(school).classroom(classroom).student(student)
                .status(TokenBoostRequestStatus.PENDING_ADMIN).build();
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(tokenBoostRequestRepository.findByIdForUpdate(reqId)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.reviewBoostRequest(teacherPrincipal, reqId,
                ReviewTokenBoostRequestDto.builder().action("APPROVE").build()))
                .isInstanceOf(DataConflictException.class);
    }

    @Test
    void reviewBoostRequest_adminAlreadyProcessed_throwsDataConflict() {
        UUID reqId = UUID.randomUUID();
        TokenBoostRequest req = TokenBoostRequest.builder()
                .id(reqId).school(school).student(student)
                .status(TokenBoostRequestStatus.APPROVED).build();
        when(userRepository.findById(schoolAdmin.getUid())).thenReturn(Optional.of(schoolAdmin));
        when(tokenBoostRequestRepository.findByIdForUpdate(reqId)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.reviewBoostRequest(adminPrincipal, reqId,
                ReviewTokenBoostRequestDto.builder().action("APPROVE").build()))
                .isInstanceOf(DataConflictException.class);
    }

    @Test
    void reviewBoostRequest_studentRoleCannotReview_throwsAccessDenied() {
        UUID reqId = UUID.randomUUID();
        TokenBoostRequest req = TokenBoostRequest.builder()
                .id(reqId).school(school).student(student).status(TokenBoostRequestStatus.PENDING).build();
        when(userRepository.findById(student.getUid())).thenReturn(Optional.of(student));
        when(tokenBoostRequestRepository.findByIdForUpdate(reqId)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.reviewBoostRequest(studentPrincipal, reqId,
                ReviewTokenBoostRequestDto.builder().action("APPROVE").build()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void reviewBoostRequest_approveZeroTokens_throwsInvalidRequest() {
        UUID reqId = UUID.randomUUID();
        TokenBoostRequest req = TokenBoostRequest.builder()
                .id(reqId).school(school).classroom(classroom).student(student)
                .requestedTokens(500).status(TokenBoostRequestStatus.PENDING).build();
        when(userRepository.findById(schoolAdmin.getUid())).thenReturn(Optional.of(schoolAdmin));
        when(tokenBoostRequestRepository.findByIdForUpdate(reqId)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.reviewBoostRequest(adminPrincipal, reqId,
                ReviewTokenBoostRequestDto.builder().action("APPROVE").approvedTokens(0).build()))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void reviewBoostRequest_approveMissingTargetUser_throwsInvalidRequest() {
        UUID reqId = UUID.randomUUID();
        TokenBoostRequest req = TokenBoostRequest.builder()
                .id(reqId).school(school).student(null).requester(null)
                .requestedTokens(500).status(TokenBoostRequestStatus.PENDING_ADMIN).build();
        when(userRepository.findById(schoolAdmin.getUid())).thenReturn(Optional.of(schoolAdmin));
        when(tokenBoostRequestRepository.findByIdForUpdate(reqId)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.reviewBoostRequest(adminPrincipal, reqId,
                ReviewTokenBoostRequestDto.builder().action("APPROVE").build()))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void reviewBoostRequest_adminApproveInsufficientPool_throwsInvalidRequest() {
        school.setUnallocatedTokenQuota(100);
        UUID reqId = UUID.randomUUID();
        TokenBoostRequest req = TokenBoostRequest.builder()
                .id(reqId).school(school).student(student).requester(student)
                .requestedTokens(500).status(TokenBoostRequestStatus.PENDING_ADMIN).build();
        when(userRepository.findById(schoolAdmin.getUid())).thenReturn(Optional.of(schoolAdmin));
        when(tokenBoostRequestRepository.findByIdForUpdate(reqId)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.reviewBoostRequest(adminPrincipal, reqId,
                ReviewTokenBoostRequestDto.builder().action("APPROVE").build()))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void reviewBoostRequest_adminApproveForTeacherTarget_usesTeacherDailyLimit() {
        UUID reqId = UUID.randomUUID();
        TokenBoostRequest req = TokenBoostRequest.builder()
                .id(reqId).school(school).student(teacher).requester(teacher).requesterRole(UserRole.TEACHER)
                .requestedTokens(2000).status(TokenBoostRequestStatus.PENDING_ADMIN).build();
        when(userRepository.findById(schoolAdmin.getUid())).thenReturn(Optional.of(schoolAdmin));
        when(tokenBoostRequestRepository.findByIdForUpdate(reqId)).thenReturn(Optional.of(req));
        when(tokenBoostRequestRepository.save(any(TokenBoostRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        TokenBoostRequestResponse resp = service.reviewBoostRequest(adminPrincipal, reqId,
                ReviewTokenBoostRequestDto.builder().action("APPROVED").reviewNote("OK").build());

        assertThat(resp.getStatus()).isEqualTo(TokenBoostRequestStatus.APPROVED);
        assertThat(resp.getApprovedTokens()).isEqualTo(2000);
        assertThat(resp.getAdminReviewedByUid()).isEqualTo(schoolAdmin.getUid());
        assertThat(teacher.getDailyBonusTokens()).isEqualTo(2000);
    }

    @Test
    void reviewBoostRequest_adminEscalate_throwsInvalidRequest() {
        UUID reqId = UUID.randomUUID();
        TokenBoostRequest req = TokenBoostRequest.builder()
                .id(reqId).school(school).student(student)
                .requestedTokens(500).status(TokenBoostRequestStatus.PENDING).build();
        when(userRepository.findById(schoolAdmin.getUid())).thenReturn(Optional.of(schoolAdmin));
        when(tokenBoostRequestRepository.findByIdForUpdate(reqId)).thenReturn(Optional.of(req));

        assertThatThrownBy(() -> service.reviewBoostRequest(adminPrincipal, reqId,
                ReviewTokenBoostRequestDto.builder().action("ESCALATE").build()))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void reviewBoostRequest_rejectByTeacherAndAdmin_andInvalidAction() {
        UUID reqId1 = UUID.randomUUID();
        TokenBoostRequest req1 = TokenBoostRequest.builder()
                .id(reqId1).school(school).classroom(classroom).student(student).requester(student)
                .requestedTokens(500).status(TokenBoostRequestStatus.PENDING).build();
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(tokenBoostRequestRepository.findByIdForUpdate(reqId1)).thenReturn(Optional.of(req1));
        when(tokenBoostRequestRepository.save(any(TokenBoostRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        TokenBoostRequestResponse teacherReject = service.reviewBoostRequest(teacherPrincipal, reqId1,
                ReviewTokenBoostRequestDto.builder().action("REJECT").reviewNote("Not needed").build());
        assertThat(teacherReject.getStatus()).isEqualTo(TokenBoostRequestStatus.REJECTED);
        assertThat(teacherReject.getApprovedTokens()).isEqualTo(0);
        assertThat(teacherReject.getTeacherReviewedByUid()).isEqualTo(teacher.getUid());

        UUID reqId2 = UUID.randomUUID();
        TokenBoostRequest req2 = TokenBoostRequest.builder()
                .id(reqId2).school(school).student(student).requester(student)
                .requestedTokens(500).status(TokenBoostRequestStatus.PENDING_ADMIN).build();
        when(userRepository.findById(schoolAdmin.getUid())).thenReturn(Optional.of(schoolAdmin));
        when(tokenBoostRequestRepository.findByIdForUpdate(reqId2)).thenReturn(Optional.of(req2));

        TokenBoostRequestResponse adminReject = service.reviewBoostRequest(adminPrincipal, reqId2,
                ReviewTokenBoostRequestDto.builder().action("REJECTED").reviewNote("Budget limit").build());
        assertThat(adminReject.getStatus()).isEqualTo(TokenBoostRequestStatus.REJECTED);
        assertThat(adminReject.getAdminReviewedByUid()).isEqualTo(schoolAdmin.getUid());

        UUID reqId3 = UUID.randomUUID();
        TokenBoostRequest req3 = TokenBoostRequest.builder()
                .id(reqId3).school(school).student(student).status(TokenBoostRequestStatus.PENDING_ADMIN).build();
        when(tokenBoostRequestRepository.findByIdForUpdate(reqId3)).thenReturn(Optional.of(req3));

        assertThatThrownBy(() -> service.reviewBoostRequest(adminPrincipal, reqId3,
                ReviewTokenBoostRequestDto.builder().action("INVALID").build()))
                .isInstanceOf(InvalidRequestException.class);
    }
}
