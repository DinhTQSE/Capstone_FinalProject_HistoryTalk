package com.historytalk.service.classroom;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.classroom.ClassroomResponse;
import com.historytalk.dto.classroom.CreateClassroomRequest;
import com.historytalk.dto.classroom.PromoteClassroomRequest;
import com.historytalk.dto.classroom.PromoteClassroomResponse;
import com.historytalk.dto.classroom.UpdateClassroomRequest;
import com.historytalk.entity.classroom.ClassStudent;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.AccountStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.UserRepository;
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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ClassroomServiceImplTest {

    @Mock
    private ClassroomRepository classroomRepository;

    @Mock
    private ClassStudentRepository classStudentRepository;

    @Mock
    private SchoolRepository schoolRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private SmartClassCodeGenerator smartClassCodeGenerator;

    @InjectMocks
    private ClassroomServiceImpl classroomService;

    private UUID schoolId;
    private School school;
    private User teacher;
    private User studentUser;
    private UserPrincipal adminPrincipal;
    private UserPrincipal teacherPrincipal;
    private UserPrincipal studentPrincipal;

    @BeforeEach
    void setUp() {
        schoolId = UUID.randomUUID();
        school = School.builder()
                .id(schoolId)
                .schoolCode("CVA")
                .name("THPT Chu Văn An")
                .build();

        teacher = User.builder()
                .uid(UUID.randomUUID())
                .userName("cva_gv_01")
                .fullName("Nguyễn Thị Mai")
                .role(UserRole.TEACHER)
                .school(school)
                .build();

        User adminUser = User.builder()
                .uid(UUID.randomUUID())
                .userName("cva_admin")
                .role(UserRole.SCHOOL_ADMIN)
                .school(school)
                .build();

        studentUser = User.builder()
                .uid(UUID.randomUUID())
                .userName("cva_hs_01")
                .fullName("Trần Quốc Dinh")
                .role(UserRole.SCHOOL_STUDENT)
                .school(school)
                .build();

        adminPrincipal = new UserPrincipal(adminUser);
        teacherPrincipal = new UserPrincipal(teacher);
        studentPrincipal = new UserPrincipal(studentUser);
    }

    @Test
    @DisplayName("Create classroom successfully by School Admin")
    void createClassroom_Success() {
        CreateClassroomRequest request = CreateClassroomRequest.builder()
                .className("10A1")
                .gradeLevel(10)
                .academicYear(2026)
                .teacherId(teacher.getUid())
                .description("Lớp chuyên sử")
                .build();

        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(classroomRepository.existsBySchoolIdAndClassNameIgnoreCaseAndAcademicYearAndDeletedAtIsNull(
                schoolId, "10A1", 2026)).thenReturn(false);
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(smartClassCodeGenerator.generateClassCode("CVA", "10A1", 2026)).thenReturn("CVA-10A1-2026");

        Classroom savedClassroom = Classroom.builder()
                .id(UUID.randomUUID())
                .school(school)
                .teacher(teacher)
                .className("10A1")
                .classCode("CVA-10A1-2026")
                .gradeLevel(10)
                .academicYear(2026)
                .status("ACTIVE")
                .build();

        when(classroomRepository.save(any(Classroom.class))).thenReturn(savedClassroom);

        ClassroomResponse response = classroomService.createClassroom(request, adminPrincipal);

        assertNotNull(response);
        assertEquals("10A1", response.getClassName());
        assertEquals("CVA-10A1-2026", response.getClassCode());
        assertNotNull(response.getTeacher());
        assertEquals("Nguyễn Thị Mai", response.getTeacher().getFullName());

        verify(classroomRepository).save(any(Classroom.class));
    }

    @Test
    @DisplayName("Create classroom throws DataConflictException when class name duplicates in academic year")
    void createClassroom_Throws_WhenDuplicateNameInAcademicYear() {
        CreateClassroomRequest request = CreateClassroomRequest.builder()
                .className("10A1")
                .gradeLevel(10)
                .academicYear(2026)
                .build();

        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(classroomRepository.existsBySchoolIdAndClassNameIgnoreCaseAndAcademicYearAndDeletedAtIsNull(
                schoolId, "10A1", 2026)).thenReturn(true);

        assertThrows(DataConflictException.class, () ->
                classroomService.createClassroom(request, adminPrincipal));

        verify(classroomRepository, never()).save(any());
    }

    @Test
    @DisplayName("Create classroom throws InvalidRequestException when teacher belongs to different school")
    void createClassroom_Throws_WhenTeacherBelongsToDifferentSchool() {
        School otherSchool = School.builder().id(UUID.randomUUID()).schoolCode("LQD").build();
        User otherTeacher = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(otherSchool).build();

        CreateClassroomRequest request = CreateClassroomRequest.builder()
                .className("10A1")
                .gradeLevel(10)
                .academicYear(2026)
                .teacherId(otherTeacher.getUid())
                .build();

        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(classroomRepository.existsBySchoolIdAndClassNameIgnoreCaseAndAcademicYearAndDeletedAtIsNull(
                schoolId, "10A1", 2026)).thenReturn(false);
        when(userRepository.findById(otherTeacher.getUid())).thenReturn(Optional.of(otherTeacher));

        assertThrows(InvalidRequestException.class, () ->
                classroomService.createClassroom(request, adminPrincipal));
    }

    @Test
    @DisplayName("Update classroom successfully by School Admin")
    void updateClassroom_Success() {
        UUID classroomId = UUID.randomUUID();
        Classroom classroom = Classroom.builder()
                .id(classroomId)
                .school(school)
                .teacher(teacher)
                .className("10A1")
                .academicYear(2026)
                .gradeLevel(10)
                .status("ACTIVE")
                .build();

        UpdateClassroomRequest request = UpdateClassroomRequest.builder()
                .className("10A1 Chuyên")
                .description("Cập nhật mô tả")
                .dailyTokenQuota(8000)
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId))
                .thenReturn(Optional.of(classroom));
        when(classroomRepository.existsBySchoolIdAndClassNameIgnoreCaseAndAcademicYearAndIdNotAndDeletedAtIsNull(
                schoolId, "10A1 Chuyên", 2026, classroomId)).thenReturn(false);
        when(classroomRepository.save(any(Classroom.class))).thenReturn(classroom);
        when(classStudentRepository.countByClassroomIdAndStatus(classroomId, "ACTIVE")).thenReturn(35L);

        ClassroomResponse response = classroomService.updateClassroom(classroomId, request, adminPrincipal);

        assertNotNull(response);
        assertEquals("10A1 Chuyên", response.getClassName());
        assertEquals(8000, response.getDailyTokenQuota());
        assertEquals(35L, response.getStudentCount());
    }

    @Test
    @DisplayName("Teacher updating another teacher's classroom throws AccessDeniedException")
    void updateClassroom_Throws_TeacherNotOwner() {
        UUID classroomId = UUID.randomUUID();
        User otherTeacher = User.builder().uid(UUID.randomUUID()).school(school).build();
        Classroom classroom = Classroom.builder()
                .id(classroomId)
                .school(school)
                .teacher(otherTeacher)
                .className("10A1")
                .academicYear(2026)
                .build();

        UpdateClassroomRequest request = UpdateClassroomRequest.builder()
                .className("10A2")
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId))
                .thenReturn(Optional.of(classroom));

        assertThrows(AccessDeniedException.class, () ->
                classroomService.updateClassroom(classroomId, request, teacherPrincipal));
    }

    @Test
    @DisplayName("Delete classroom sets soft-delete timestamp")
    void deleteClassroom_Success() {
        UUID classroomId = UUID.randomUUID();
        Classroom classroom = Classroom.builder()
                .id(classroomId)
                .school(school)
                .className("10A1")
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId))
                .thenReturn(Optional.of(classroom));

        classroomService.deleteClassroom(classroomId, adminPrincipal);

        assertNotNull(classroom.getDeletedAt());
        verify(classroomRepository).save(classroom);
    }

    @Test
    @DisplayName("Get classroom by ID returns details with student count")
    void getClassroomById_Success() {
        UUID classroomId = UUID.randomUUID();
        Classroom classroom = Classroom.builder()
                .id(classroomId)
                .school(school)
                .teacher(teacher)
                .className("10A1")
                .classCode("CVA-10A1-2026")
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId))
                .thenReturn(Optional.of(classroom));
        when(classStudentRepository.countByClassroomIdAndStatus(classroomId, "ACTIVE")).thenReturn(40L);

        ClassroomResponse response = classroomService.getClassroomById(classroomId, adminPrincipal);

        assertNotNull(response);
        assertEquals("10A1", response.getClassName());
        assertEquals(40L, response.getStudentCount());
    }

    @Test
    @DisplayName("Get school classrooms paginated")
    void getSchoolClassrooms_Success() {
        Pageable pageable = PageRequest.of(0, 10);
        Classroom classroom = Classroom.builder()
                .id(UUID.randomUUID())
                .school(school)
                .className("10A1")
                .build();
        Page<Classroom> page = new PageImpl<>(List.of(classroom), pageable, 1);

        when(classroomRepository.searchSchoolClassrooms(
                eq(schoolId), eq("10A1"), eq(10), eq(2026), eq("ACTIVE"), eq(pageable)))
                .thenReturn(page);
        when(classStudentRepository.countByClassroomIdsAndStatus(eq(List.of(classroom.getId())), eq("ACTIVE")))
                .thenReturn(List.<Object[]>of(new Object[]{classroom.getId(), 20L}));

        PaginatedResponse<ClassroomResponse> result = classroomService.getSchoolClassrooms(
                "10A1", 10, 2026, "active", pageable, adminPrincipal);

        assertNotNull(result);
        assertEquals(1, result.getContent().size());
        assertEquals(1L, result.getTotalElements());
        assertEquals(20L, result.getContent().get(0).getStudentCount());
    }

    @Test
    @DisplayName("Get school classrooms throws InvalidRequestException when status filter is invalid")
    void getSchoolClassrooms_InvalidStatus_Throws() {
        assertThrows(InvalidRequestException.class, () ->
                classroomService.getSchoolClassrooms(null, null, null, "DELETED", PageRequest.of(0, 10), adminPrincipal));
    }

    @Test
    @DisplayName("Get teacher classrooms filters by status")
    void getTeacherClassrooms_WithStatusFilter_Success() {
        Pageable pageable = PageRequest.of(0, 10);
        Classroom archived = Classroom.builder()
                .id(UUID.randomUUID())
                .school(school)
                .teacher(teacher)
                .className("10A1")
                .status("ARCHIVED")
                .build();
        Page<Classroom> page = new PageImpl<>(List.of(archived), pageable, 1);

        when(classroomRepository.searchTeacherClassrooms(
                eq(schoolId), eq(teacher.getUid()), eq(2025), eq("ARCHIVED"), eq(pageable)))
                .thenReturn(page);
        when(classStudentRepository.countByClassroomIdsAndStatus(eq(List.of(archived.getId())), eq("ACTIVE")))
                .thenReturn(List.<Object[]>of(new Object[]{archived.getId(), 15L}));

        PaginatedResponse<ClassroomResponse> result = classroomService.getTeacherClassrooms(
                2025, "ARCHIVED", pageable, teacherPrincipal);

        assertEquals(1, result.getContent().size());
        assertEquals("ARCHIVED", result.getContent().get(0).getStatus());
        assertEquals(15L, result.getContent().get(0).getStudentCount());
    }

    @Test
    @DisplayName("Get student classrooms returns list of classrooms student is enrolled in")
    void getStudentClassrooms_Success() {
        Classroom classroom = Classroom.builder()
                .id(UUID.randomUUID())
                .school(school)
                .className("10A1")
                .build();

        when(classStudentRepository.findClassroomsByStudentUid(studentUser.getUid()))
                .thenReturn(List.of(classroom));
        lenient().when(classStudentRepository.countByClassroomIdsAndStatus(any(), eq("ACTIVE")))
                .thenReturn(List.<Object[]>of(new Object[]{classroom.getId(), 30L}));

        List<ClassroomResponse> list = classroomService.getStudentClassrooms(studentPrincipal);

        assertNotNull(list);
        assertEquals(1, list.size());
        assertEquals("10A1", list.get(0).getClassName());
    }

    @Test
    @DisplayName("Create classroom throws InvalidRequestException when class name grade mismatches selected gradeLevel")
    void createClassroom_Throws_WhenClassNameGradeMismatchesGradeLevel() {
        CreateClassroomRequest shortNameRequest = CreateClassroomRequest.builder()
                .className("10A3")
                .gradeLevel(12)
                .academicYear(2026)
                .build();

        InvalidRequestException ex1 = assertThrows(InvalidRequestException.class, () ->
                classroomService.createClassroom(shortNameRequest, adminPrincipal));
        assertTrue(ex1.getMessage().contains("10"));
        assertTrue(ex1.getMessage().contains("12"));

        CreateClassroomRequest prefixedNameRequest = CreateClassroomRequest.builder()
                .className("Lớp 10A3")
                .gradeLevel(12)
                .academicYear(2026)
                .build();

        assertThrows(InvalidRequestException.class, () ->
                classroomService.createClassroom(prefixedNameRequest, adminPrincipal));

        verify(classroomRepository, never()).save(any());
    }

    @Test
    @DisplayName("Create classroom throws InvalidRequestException when gradeLevel is outside 1..12")
    void createClassroom_Throws_WhenGradeLevelOutOfRange() {
        CreateClassroomRequest highGradeRequest = CreateClassroomRequest.builder()
                .className("10A3")
                .gradeLevel(13)
                .academicYear(2026)
                .build();

        assertThrows(InvalidRequestException.class, () ->
                classroomService.createClassroom(highGradeRequest, adminPrincipal));

        CreateClassroomRequest zeroGradeRequest = CreateClassroomRequest.builder()
                .className("Chuyên Sử")
                .gradeLevel(0)
                .academicYear(2026)
                .build();

        assertThrows(InvalidRequestException.class, () ->
                classroomService.createClassroom(zeroGradeRequest, adminPrincipal));

        verify(classroomRepository, never()).save(any());
    }

    @Test
    @DisplayName("Create classroom succeeds when class name has no leading grade prefix")
    void createClassroom_Success_WhenClassNameHasNoLeadingGrade() {
        CreateClassroomRequest request = CreateClassroomRequest.builder()
                .className("Lớp Chuyên Sử")
                .gradeLevel(12)
                .academicYear(2026)
                .build();

        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(classroomRepository.existsBySchoolIdAndClassNameIgnoreCaseAndAcademicYearAndDeletedAtIsNull(
                schoolId, "Lớp Chuyên Sử", 2026)).thenReturn(false);
        when(smartClassCodeGenerator.generateClassCode("CVA", "Lớp Chuyên Sử", 2026)).thenReturn("CVA-CHUYENSU-2026");

        Classroom savedClassroom = Classroom.builder()
                .id(UUID.randomUUID())
                .school(school)
                .className("Lớp Chuyên Sử")
                .classCode("CVA-CHUYENSU-2026")
                .gradeLevel(12)
                .academicYear(2026)
                .status("ACTIVE")
                .build();
        when(classroomRepository.save(any(Classroom.class))).thenReturn(savedClassroom);

        ClassroomResponse response = classroomService.createClassroom(request, adminPrincipal);

        assertNotNull(response);
        assertEquals("Lớp Chuyên Sử", response.getClassName());
        assertEquals(12, response.getGradeLevel());
    }

    @Test
    @DisplayName("Update classroom throws InvalidRequestException when gradeLevel changed to mismatch className")
    void updateClassroom_Throws_WhenGradeLevelChangedToMismatchClassName() {
        UUID classroomId = UUID.randomUUID();
        Classroom classroom = Classroom.builder()
                .id(classroomId)
                .school(school)
                .className("10A3")
                .gradeLevel(10)
                .academicYear(2026)
                .status("ACTIVE")
                .build();

        UpdateClassroomRequest request = UpdateClassroomRequest.builder()
                .gradeLevel(12)
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId))
                .thenReturn(Optional.of(classroom));

        assertThrows(InvalidRequestException.class, () ->
                classroomService.updateClassroom(classroomId, request, adminPrincipal));
        verify(classroomRepository, never()).save(any());
    }

    @Test
    @DisplayName("Update classroom throws InvalidRequestException when className changed to mismatch gradeLevel")
    void updateClassroom_Throws_WhenClassNameChangedToMismatchGradeLevel() {
        UUID classroomId = UUID.randomUUID();
        Classroom classroom = Classroom.builder()
                .id(classroomId)
                .school(school)
                .className("10A3")
                .gradeLevel(10)
                .academicYear(2026)
                .status("ACTIVE")
                .build();

        UpdateClassroomRequest request = UpdateClassroomRequest.builder()
                .className("12A3")
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId))
                .thenReturn(Optional.of(classroom));

        assertThrows(InvalidRequestException.class, () ->
                classroomService.updateClassroom(classroomId, request, adminPrincipal));
        verify(classroomRepository, never()).save(any());
    }

    @Test
    @DisplayName("Update classroom succeeds when both className and gradeLevel updated together")
    void updateClassroom_Success_WhenBothClassNameAndGradeLevelUpdatedTogether() {
        UUID classroomId = UUID.randomUUID();
        Classroom classroom = Classroom.builder()
                .id(classroomId)
                .school(school)
                .className("10A3")
                .gradeLevel(10)
                .academicYear(2026)
                .status("ACTIVE")
                .build();

        UpdateClassroomRequest request = UpdateClassroomRequest.builder()
                .className("12A3")
                .gradeLevel(12)
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId))
                .thenReturn(Optional.of(classroom));
        when(classroomRepository.existsBySchoolIdAndClassNameIgnoreCaseAndAcademicYearAndIdNotAndDeletedAtIsNull(
                schoolId, "12A3", 2026, classroomId)).thenReturn(false);
        when(classroomRepository.save(any(Classroom.class))).thenAnswer(inv -> inv.getArgument(0));
        when(classStudentRepository.countByClassroomIdAndStatus(classroomId, "ACTIVE")).thenReturn(0L);

        ClassroomResponse response = classroomService.updateClassroom(classroomId, request, adminPrincipal);

        assertNotNull(response);
        assertEquals("12A3", response.getClassName());
        assertEquals(12, response.getGradeLevel());
    }

    @Test
    @DisplayName("Promote classroom creates new active class and enrolls eligible students without mutating archived source")
    void promoteClassroom_Success() {
        UUID sourceClassId = UUID.randomUUID();
        UUID targetClassId = UUID.randomUUID();

        Classroom sourceClass = Classroom.builder()
                .id(sourceClassId)
                .school(school)
                .className("10A1")
                .classCode("CVA-10A1-2025")
                .gradeLevel(10)
                .academicYear(2025)
                .status("ARCHIVED")
                .build();

        User eligibleStudent = User.builder()
                .uid(UUID.randomUUID())
                .studentCode("HS01")
                .fullName("Nguyễn An")
                .role(UserRole.SCHOOL_STUDENT)
                .school(school)
                .accountStatus(AccountStatus.ACTIVE)
                .build();
        User alreadyActiveStudent = User.builder()
                .uid(UUID.randomUUID())
                .studentCode("HS02")
                .fullName("Trần Bình")
                .role(UserRole.SCHOOL_STUDENT)
                .school(school)
                .accountStatus(AccountStatus.ACTIVE)
                .build();
        User deactivatedStudent = User.builder()
                .uid(UUID.randomUUID())
                .studentCode("HS03")
                .fullName("Lê Cúc")
                .role(UserRole.SCHOOL_STUDENT)
                .school(school)
                .accountStatus(AccountStatus.DEACTIVATED)
                .build();
        Classroom otherActiveClass = Classroom.builder()
                .id(UUID.randomUUID())
                .school(school)
                .className("11A2")
                .status("ACTIVE")
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(sourceClassId, schoolId))
                .thenReturn(Optional.of(sourceClass));
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(classroomRepository.existsBySchoolIdAndClassNameIgnoreCaseAndAcademicYearAndDeletedAtIsNull(
                schoolId, "11A1", 2026)).thenReturn(false);
        when(userRepository.findById(teacher.getUid())).thenReturn(Optional.of(teacher));
        when(smartClassCodeGenerator.generateClassCode("CVA", "11A1", 2026)).thenReturn("CVA-11A1-2026");
        when(classroomRepository.save(any(Classroom.class))).thenAnswer(inv -> {
            Classroom c = inv.getArgument(0);
            c.setId(targetClassId);
            return c;
        });

        when(classStudentRepository.findActiveRosterWithStudents(sourceClassId, schoolId))
                .thenReturn(List.of(
                        ClassStudent.builder().classroom(sourceClass).student(eligibleStudent).status("ACTIVE").build(),
                        ClassStudent.builder().classroom(sourceClass).student(alreadyActiveStudent).status("ACTIVE").build(),
                        ClassStudent.builder().classroom(sourceClass).student(deactivatedStudent).status("ACTIVE").build()
                ));
        when(classStudentRepository.findActiveEnrollmentsByStudentUids(any()))
                .thenReturn(List.of(
                        ClassStudent.builder().classroom(otherActiveClass).student(alreadyActiveStudent).status("ACTIVE").build()
                ));

        PromoteClassroomRequest request = PromoteClassroomRequest.builder()
                .className("11A1")
                .gradeLevel(11)
                .academicYear(2026)
                .teacherId(teacher.getUid())
                .studentIds(List.of(eligibleStudent.getUid(), alreadyActiveStudent.getUid(), deactivatedStudent.getUid()))
                .build();

        PromoteClassroomResponse response = classroomService.promoteClassroom(sourceClassId, request, adminPrincipal);

        assertNotNull(response);
        assertEquals(sourceClassId, response.getSourceClassroomId());
        assertEquals("11A1", response.getClassroom().getClassName());
        assertEquals("ACTIVE", response.getClassroom().getStatus());
        assertEquals(1L, response.getClassroom().getStudentCount());
        assertEquals(3, response.getEnrollmentResult().getTotalRequested());
        assertEquals(1, response.getEnrollmentResult().getSuccessCount());
        assertEquals(1, response.getEnrollmentResult().getAlreadyEnrolledCount());
        assertEquals(2, response.getEnrollmentResult().getNotes().size());
        verify(classStudentRepository).saveAll(argThat(list -> {
            int count = 0;
            for (ClassStudent cs : list) {
                count++;
                assertEquals(targetClassId, cs.getClassroom().getId());
                assertEquals(eligibleStudent.getUid(), cs.getStudent().getUid());
            }
            return count == 1;
        }));
    }

    @Test
    @DisplayName("Promote classroom throws InvalidRequestException when source classroom is not ARCHIVED")
    void promoteClassroom_Throws_WhenSourceNotArchived() {
        UUID sourceClassId = UUID.randomUUID();
        Classroom activeSource = Classroom.builder()
                .id(sourceClassId)
                .school(school)
                .className("10A1")
                .status("ACTIVE")
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(sourceClassId, schoolId))
                .thenReturn(Optional.of(activeSource));

        PromoteClassroomRequest request = PromoteClassroomRequest.builder()
                .className("11A1")
                .gradeLevel(11)
                .academicYear(2026)
                .build();

        assertThrows(InvalidRequestException.class, () ->
                classroomService.promoteClassroom(sourceClassId, request, adminPrincipal));
        verify(classroomRepository, never()).save(any());
    }

    @Test
    @DisplayName("Promote classroom throws AccessDeniedException when called by Teacher")
    void promoteClassroom_Throws_WhenTeacherRole() {
        UUID sourceClassId = UUID.randomUUID();
        PromoteClassroomRequest request = PromoteClassroomRequest.builder()
                .className("11A1")
                .gradeLevel(11)
                .academicYear(2026)
                .build();

        assertThrows(AccessDeniedException.class, () ->
                classroomService.promoteClassroom(sourceClassId, request, teacherPrincipal));
        verify(classroomRepository, never()).save(any());
    }

    @Test
    @DisplayName("Promote classroom throws DataConflictException on duplicate className and academicYear")
    void promoteClassroom_Throws_WhenDuplicateClassName() {
        UUID sourceClassId = UUID.randomUUID();
        Classroom archivedSource = Classroom.builder()
                .id(sourceClassId)
                .school(school)
                .className("10A1")
                .status("ARCHIVED")
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(sourceClassId, schoolId))
                .thenReturn(Optional.of(archivedSource));
        when(schoolRepository.findById(schoolId)).thenReturn(Optional.of(school));
        when(classroomRepository.existsBySchoolIdAndClassNameIgnoreCaseAndAcademicYearAndDeletedAtIsNull(
                schoolId, "11A1", 2026)).thenReturn(true);

        PromoteClassroomRequest request = PromoteClassroomRequest.builder()
                .className("11A1")
                .gradeLevel(11)
                .academicYear(2026)
                .build();

        assertThrows(DataConflictException.class, () ->
                classroomService.promoteClassroom(sourceClassId, request, adminPrincipal));
    }

    @Test
    @DisplayName("Update classroom blocks reactivating ARCHIVED class when student is already in another ACTIVE class")
    void updateClassroom_ReactivateArchivedClass_WithStudentInAnotherActiveClass_ThrowsDataConflict() {
        UUID archivedClassId = UUID.randomUUID();
        UUID activeClassId = UUID.randomUUID();
        Classroom archivedClass = Classroom.builder()
                .id(archivedClassId)
                .school(school)
                .className("10A2")
                .gradeLevel(10)
                .academicYear(2026)
                .status("ARCHIVED")
                .build();
        Classroom activeClass = Classroom.builder()
                .id(activeClassId)
                .school(school)
                .className("11A2")
                .gradeLevel(11)
                .academicYear(2027)
                .status("ACTIVE")
                .build();
        User movedStudent = User.builder()
                .uid(UUID.randomUUID())
                .studentCode("BVB01")
                .fullName("Nguyễn Minh Khôi")
                .role(UserRole.SCHOOL_STUDENT)
                .school(school)
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(archivedClassId, schoolId))
                .thenReturn(Optional.of(archivedClass));
        when(classStudentRepository.findActiveRosterWithStudents(archivedClassId, schoolId))
                .thenReturn(List.of(ClassStudent.builder().classroom(archivedClass).student(movedStudent).status("ACTIVE").build()));
        when(classStudentRepository.findActiveEnrollmentsByStudentUids(any()))
                .thenReturn(List.of(ClassStudent.builder().classroom(activeClass).student(movedStudent).status("ACTIVE").build()));

        UpdateClassroomRequest request = UpdateClassroomRequest.builder()
                .status("ACTIVE")
                .build();

        DataConflictException ex = assertThrows(DataConflictException.class, () ->
                classroomService.updateClassroom(archivedClassId, request, adminPrincipal));
        assertTrue(ex.getMessage().contains("11A2"));
        assertTrue(ex.getMessage().contains("BVB01"));
        verify(classroomRepository, never()).save(any());
    }

    @Test
    @DisplayName("Update classroom allows reactivating ARCHIVED class when no student is in another ACTIVE class")
    void updateClassroom_ReactivateArchivedClass_WithoutConflicts_Succeeds() {
        UUID archivedClassId = UUID.randomUUID();
        Classroom archivedClass = Classroom.builder()
                .id(archivedClassId)
                .school(school)
                .className("10A2")
                .gradeLevel(10)
                .academicYear(2026)
                .status("ARCHIVED")
                .build();
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(archivedClassId, schoolId))
                .thenReturn(Optional.of(archivedClass));
        when(classStudentRepository.findActiveRosterWithStudents(archivedClassId, schoolId))
                .thenReturn(List.of(ClassStudent.builder().classroom(archivedClass).student(studentUser).status("ACTIVE").build()));
        when(classStudentRepository.findActiveEnrollmentsByStudentUids(any()))
                .thenReturn(Collections.emptyList());
        when(classroomRepository.save(any(Classroom.class))).thenAnswer(inv -> inv.getArgument(0));
        when(classStudentRepository.countByClassroomIdAndStatus(archivedClassId, "ACTIVE")).thenReturn(1L);

        UpdateClassroomRequest request = UpdateClassroomRequest.builder()
                .status("ACTIVE")
                .build();

        ClassroomResponse response = classroomService.updateClassroom(archivedClassId, request, adminPrincipal);
        assertEquals("ACTIVE", response.getStatus());
        verify(classroomRepository).save(archivedClass);
    }
}
