package com.historytalk.service.assignment;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.assignment.AntiCheatEventLogResponse;
import com.historytalk.dto.assignment.CreateAssignmentRequest;
import com.historytalk.dto.assignment.InvalidateSubmissionRequest;
import com.historytalk.dto.assignment.SubmissionItemResponse;
import com.historytalk.dto.assignment.TeacherAssignmentResponse;
import com.historytalk.dto.assignment.UpdateAssignmentRequest;
import com.historytalk.entity.assignment.Assignment;
import com.historytalk.entity.assignment.AssignmentAntiCheatLog;
import com.historytalk.entity.assignment.AssignmentSubmission;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.AntiCheatEventType;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.repository.CharacterRepository;
import com.historytalk.repository.QuizRepository;
import org.springframework.security.access.AccessDeniedException;

import com.historytalk.repository.assignment.AssignmentAntiCheatLogRepository;
import com.historytalk.repository.assignment.AssignmentRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionBatchStatsProjection;
import com.historytalk.entity.character.Character;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
import com.historytalk.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TeacherAssignmentServiceImplTest {

    @Mock
    private AssignmentRepository assignmentRepository;
    @Mock
    private AssignmentSubmissionRepository assignmentSubmissionRepository;
    @Mock
    private AssignmentAntiCheatLogRepository assignmentAntiCheatLogRepository;
    @Mock
    private ClassroomRepository classroomRepository;
    @Mock
    private ClassStudentRepository classStudentRepository;
    @Mock
    private HistoricalContextRepository historicalContextRepository;
    @Mock
    private com.historytalk.repository.UserRepository userRepository;
    @Mock
    private QuizRepository quizRepository;
    @Mock
    private CharacterRepository characterRepository;
    @Mock
    private com.historytalk.repository.ClassLocalContentRepository classLocalContentRepository;


    @InjectMocks
    private TeacherAssignmentServiceImpl teacherAssignmentService;

    private UUID schoolId;
    private UUID teacherUid;
    private UUID classroomId;
    private UserPrincipal teacherPrincipal;
    private Classroom classroom;
    private User teacher;
    private School school;

    @BeforeEach
    void setUp() {
        schoolId = UUID.randomUUID();
        teacherUid = UUID.randomUUID();
        classroomId = UUID.randomUUID();

        school = School.builder().id(schoolId).name("THPT Chu Văn An").build();
        teacher = User.builder().uid(teacherUid).role(com.historytalk.entity.enums.UserRole.TEACHER).school(school).fullName("Thầy Hoàng").build();
        classroom = Classroom.builder()
                .id(classroomId)
                .school(school)
                .teacher(teacher)
                .className("10A1")
                .build();

        teacherPrincipal = new UserPrincipal(teacher);
    }

    /** A published school context shared with chosen classes only. */
    private HistoricalContext classOnlyContext(UUID contextId) {
        return HistoricalContext.builder()
                .contextId(contextId)
                .name("Khởi nghĩa ở quê hương")
                .school(school)
                .isPublished(true)
                .contentScope(com.historytalk.entity.enums.ContentScope.CLASS_ONLY)
                .build();
    }

    private CreateAssignmentRequest readingOf(UUID contextId) {
        return CreateAssignmentRequest.builder()
                .classId(classroomId)
                .title("Đọc tư liệu quê hương")
                .assignmentType(AssignmentType.CONTEXT_READING)
                .targetId(contextId)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(3))
                .build();
    }

    @Test
    @DisplayName("Không giao được nội dung 'Lớp được chọn' cho lớp chưa được chia sẻ, vì học sinh lớp đó không mở được")
    void testCreateAssignment_ClassOnlyContextNotSharedWithClass_Rejected() {
        UUID contextId = UUID.randomUUID();
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(historicalContextRepository.findById(contextId)).thenReturn(Optional.of(classOnlyContext(contextId)));
        when(classLocalContentRepository.findClassIdsByEntityIdAndEntityType(contextId, com.historytalk.entity.enums.EntityType.CONTEXT))
                .thenReturn(List.of(UUID.randomUUID()));

        InvalidRequestException ex = assertThrows(InvalidRequestException.class,
                () -> teacherAssignmentService.createAssignment(readingOf(contextId), teacherPrincipal));

        assertTrue(ex.getMessage().contains("chưa chia sẻ cho lớp 10A1"));
        verify(assignmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Giao được nội dung 'Lớp được chọn' cho lớp đã được chia sẻ")
    void testCreateAssignment_ClassOnlyContextSharedWithClass_Allowed() {
        UUID contextId = UUID.randomUUID();
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(userRepository.findById(teacherUid)).thenReturn(Optional.of(teacher));
        when(historicalContextRepository.findById(contextId)).thenReturn(Optional.of(classOnlyContext(contextId)));
        when(classLocalContentRepository.findClassIdsByEntityIdAndEntityType(contextId, com.historytalk.entity.enums.EntityType.CONTEXT))
                .thenReturn(List.of(classroomId));
        when(assignmentRepository.save(any(Assignment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(classStudentRepository.findEnrolledStudentUids(classroomId)).thenReturn(List.of());

        assertNotNull(teacherAssignmentService.createAssignment(readingOf(contextId), teacherPrincipal));
        verify(assignmentRepository).save(any(Assignment.class));
    }

    @Test
    @DisplayName("Tạo bài tập thành công và tự động khởi tạo submission cho học sinh ACTIVE")
    void testCreateAssignment_Success() {
        UUID contextId = UUID.randomUUID();
        HistoricalContext context = HistoricalContext.builder()
                .contextId(contextId)
                .name("Chiến thắng Điện Biên Phủ")
                .build();

        CreateAssignmentRequest req = CreateAssignmentRequest.builder()
                .classId(classroomId)
                .title("Tìm hiểu Điện Biên Phủ")
                .assignmentType(AssignmentType.CONTEXT_READING)
                .targetId(contextId)
                .minRequirement(120)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(3))
                .build();

        Assignment savedAssignment = Assignment.builder()
                .id(UUID.randomUUID())
                .classroom(classroom)
                .teacher(teacher)
                .title(req.getTitle())
                .assignmentType(req.getAssignmentType())
                .targetId(contextId)
                .minRequirement(120)
                .deadline(req.getDeadline())
                .status(AssignmentStatus.ACTIVE)
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId))
                .thenReturn(Optional.of(classroom));
        when(userRepository.findById(teacherUid)).thenReturn(Optional.of(teacher));
        when(historicalContextRepository.findById(contextId)).thenReturn(Optional.of(context));
        when(assignmentRepository.save(any(Assignment.class))).thenReturn(savedAssignment);

        UUID student1Uid = UUID.randomUUID();
        UUID student2Uid = UUID.randomUUID();
        when(classStudentRepository.findEnrolledStudentUids(classroomId))
                .thenReturn(List.of(student1Uid, student2Uid));
        when(userRepository.findAllById(any()))
                .thenReturn(List.of(User.builder().uid(student1Uid).build(), User.builder().uid(student2Uid).build()));

        TeacherAssignmentResponse response = teacherAssignmentService.createAssignment(req, teacherPrincipal);

        assertNotNull(response);
        assertEquals("Tìm hiểu Điện Biên Phủ", response.getTitle());
        assertEquals("Chiến thắng Điện Biên Phủ", response.getTargetTitle());
        assertEquals(2, response.getTotalStudents());
        verify(assignmentSubmissionRepository, times(1)).saveAll(any());
    }

    @Test
    @DisplayName("Lấy danh sách bài tập của lớp phân trang")
    void testGetAssignmentsByClassroom_Success() {
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId))
                .thenReturn(Optional.of(classroom));

        Assignment a = Assignment.builder()
                .id(UUID.randomUUID())
                .classroom(classroom)
                .title("Bài tập 1")
                .assignmentType(AssignmentType.CONTEXT_READING)
                .status(AssignmentStatus.ACTIVE)
                .build();

        when(assignmentRepository.findAssignmentsByClassroomAndOptionalStatus(eq(classroomId), any(), any()))
                .thenReturn(new PageImpl<>(List.of(a)));

        PaginatedResponse<TeacherAssignmentResponse> result = teacherAssignmentService.getAssignmentsByClassroom(
                classroomId, null, PageRequest.of(0, 10), teacherPrincipal);

        assertNotNull(result);
        assertEquals(1, result.getContent().size());
        assertEquals("Bài tập 1", result.getContent().get(0).getTitle());
    }

    @Test
    @DisplayName("Lấy danh sách bài tập của lớp với batch submission stats và target titles")
    void testGetAssignmentsByClassroom_WithBatchStatsAndTargetTitles() {
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId))
                .thenReturn(Optional.of(classroom));

        UUID quizId = UUID.randomUUID();
        UUID charId = UUID.randomUUID();
        UUID assign1 = UUID.randomUUID();
        UUID assign2 = UUID.randomUUID();

        Assignment a1 = Assignment.builder()
                .id(assign1)
                .classroom(classroom)
                .title("Bài tập Quiz")
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(quizId)
                .status(AssignmentStatus.ACTIVE)
                .build();

        Assignment a2 = Assignment.builder()
                .id(assign2)
                .classroom(classroom)
                .title("Bài tập AI Roleplay")
                .assignmentType(AssignmentType.AI_CHAT_ROLEPLAY)
                .targetId(charId)
                .status(AssignmentStatus.ACTIVE)
                .build();

        when(assignmentRepository.findAssignmentsByClassroomAndOptionalStatus(eq(classroomId), any(), any()))
                .thenReturn(new PageImpl<>(List.of(a1, a2)));

        AssignmentSubmissionBatchStatsProjection stats1 = org.mockito.Mockito.mock(AssignmentSubmissionBatchStatsProjection.class);
        when(stats1.getAssignmentId()).thenReturn(assign1);
        when(stats1.getTotalSubmissions()).thenReturn(30L);
        when(stats1.getSubmittedCount()).thenReturn(20L);
        when(stats1.getLateSubmittedCount()).thenReturn(5L);
        when(stats1.getInProgressCount()).thenReturn(2L);
        when(stats1.getNotStartedCount()).thenReturn(3L);

        when(assignmentSubmissionRepository.getSubmissionStatsByAssignmentIds(any()))
                .thenReturn(List.of(stats1));

        Quiz quiz = Quiz.builder().quizId(quizId).title("Kiểm tra Sử 10").build();
        when(quizRepository.findAllById(any())).thenReturn(List.of(quiz));

        Character character = Character.builder().characterId(charId).name("Trần Hưng Đạo").build();
        when(characterRepository.findAllById(any())).thenReturn(List.of(character));

        PaginatedResponse<TeacherAssignmentResponse> result = teacherAssignmentService.getAssignmentsByClassroom(
                classroomId, null, PageRequest.of(0, 10), teacherPrincipal);

        assertNotNull(result);
        assertEquals(2, result.getContent().size());

        TeacherAssignmentResponse resp1 = result.getContent().get(0);
        assertEquals("Bài tập Quiz", resp1.getTitle());
        assertEquals("Kiểm tra Sử 10", resp1.getTargetTitle());
        assertEquals(30L, resp1.getTotalStudents());
        assertEquals(20L, resp1.getSubmittedCount());
        assertEquals(5L, resp1.getLateSubmittedCount());
        assertEquals(2L, resp1.getInProgressCount());
        assertEquals(3L, resp1.getNotStartedCount());

        TeacherAssignmentResponse resp2 = result.getContent().get(1);
        assertEquals("Bài tập AI Roleplay", resp2.getTitle());
        assertEquals("Trần Hưng Đạo", resp2.getTargetTitle());
        assertEquals(0L, resp2.getTotalStudents());
    }

    @Test
    @DisplayName("Xem Gradebook chi tiết của bài tập")
    void testGetAssignmentGradebook_Success() {
        UUID assignmentId = UUID.randomUUID();
        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .classroom(classroom)
                .title("Bài tập lịch sử")
                .assignmentType(AssignmentType.CONTEXT_READING)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(2))
                .minRequirement(60)
                .status(AssignmentStatus.ACTIVE)
                .build();

        User student = User.builder().uid(UUID.randomUUID()).fullName("Nguyễn An").studentCode("HS01").email("an@school.edu").build();
        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(com.historytalk.entity.enums.SubmissionStatus.SUBMITTED)
                .score(new java.math.BigDecimal("9.00"))
                .build();

        when(assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)).thenReturn(Optional.of(assignment));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(assignmentSubmissionRepository.findByAssignmentId(assignmentId)).thenReturn(List.of(submission));

        var gradebook = teacherAssignmentService.getAssignmentGradebook(assignmentId, teacherPrincipal);

        assertNotNull(gradebook);
        assertEquals("Bài tập lịch sử", gradebook.getTitle());
        assertEquals(1, gradebook.getSubmissions().size());
        assertEquals("Nguyễn An", gradebook.getSubmissions().get(0).getFullName());
        assertEquals(new java.math.BigDecimal("9.00"), gradebook.getSubmissions().get(0).getScore());
    }

    @Test
    @DisplayName("Cập nhật gia hạn deadline và tự động revert LATE_SUBMITTED sang SUBMITTED")
    void testUpdateAssignment_Success_RevertsLateSubmissions() {
        UUID assignmentId = UUID.randomUUID();
        LocalDateTime oldDeadline = LocalDateTime.now(ZoneOffset.UTC).minusHours(1);
        LocalDateTime newDeadline = LocalDateTime.now(ZoneOffset.UTC).plusDays(2);
        LocalDateTime submittedAt = LocalDateTime.now(ZoneOffset.UTC).minusMinutes(30); // Nộp sau oldDeadline nhưng trước newDeadline

        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .classroom(classroom)
                .title("Bài tập cũ")
                .deadline(oldDeadline)
                .status(AssignmentStatus.ACTIVE)
                .build();

        AssignmentSubmission lateSubmission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .status(com.historytalk.entity.enums.SubmissionStatus.LATE_SUBMITTED)
                .submittedAt(submittedAt)
                .build();

        when(assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)).thenReturn(Optional.of(assignment));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(assignmentSubmissionRepository.findByAssignmentIdAndStatus(assignmentId, com.historytalk.entity.enums.SubmissionStatus.LATE_SUBMITTED))
                .thenReturn(List.of(lateSubmission));
        when(assignmentRepository.save(any(Assignment.class))).thenReturn(assignment);

        com.historytalk.dto.assignment.UpdateAssignmentRequest req = com.historytalk.dto.assignment.UpdateAssignmentRequest.builder()
                .title("Bài tập mới gia hạn")
                .deadline(newDeadline)
                .build();

        var resp = teacherAssignmentService.updateAssignment(assignmentId, req, teacherPrincipal);

        assertNotNull(resp);
        assertEquals("Bài tập mới gia hạn", resp.getTitle());
        assertEquals(com.historytalk.entity.enums.SubmissionStatus.SUBMITTED, lateSubmission.getStatus());
        verify(assignmentSubmissionRepository, times(1)).save(lateSubmission);
    }

    @Test
    @DisplayName("Hủy bài tập (Soft delete sang CANCELLED)")
    void testCancelAssignment_Success() {
        UUID assignmentId = UUID.randomUUID();
        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .classroom(classroom)
                .status(AssignmentStatus.ACTIVE)
                .build();

        when(assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)).thenReturn(Optional.of(assignment));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));

        teacherAssignmentService.cancelAssignment(assignmentId, teacherPrincipal);

        assertEquals(AssignmentStatus.CANCELLED, assignment.getStatus());
        verify(assignmentRepository, times(1)).save(assignment);
    }

    @Test
    @DisplayName("Tạo bài tập Quiz thành công khi Quiz đã công bố và cùng trường")
    void testCreateAssignment_QuizTest_Success() {
        UUID quizId = UUID.randomUUID();
        Quiz quiz = Quiz.builder()
                .quizId(quizId)
                .title("Trắc nghiệm Chiến dịch Điện Biên Phủ")
                .isPublished(true)
                .createdBy(teacher)
                .build();

        CreateAssignmentRequest req = CreateAssignmentRequest.builder()
                .classId(classroomId)
                .title("Kiểm tra 15 phút Điện Biên Phủ")
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(quizId)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(2))
                .build();

        Assignment savedAssignment = Assignment.builder()
                .id(UUID.randomUUID())
                .classroom(classroom)
                .teacher(teacher)
                .title(req.getTitle())
                .assignmentType(req.getAssignmentType())
                .targetId(quizId)
                .minRequirement(1)
                .deadline(req.getDeadline())
                .status(AssignmentStatus.ACTIVE)
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(userRepository.findById(teacherUid)).thenReturn(Optional.of(teacher));
        when(quizRepository.findById(quizId)).thenReturn(Optional.of(quiz));
        when(assignmentRepository.save(any(Assignment.class))).thenReturn(savedAssignment);
        when(classStudentRepository.findEnrolledStudentUids(classroomId)).thenReturn(List.of());

        TeacherAssignmentResponse response = teacherAssignmentService.createAssignment(req, teacherPrincipal);

        assertNotNull(response);
        assertEquals("Kiểm tra 15 phút Điện Biên Phủ", response.getTitle());
        assertEquals("Trắc nghiệm Chiến dịch Điện Biên Phủ", response.getTargetTitle());
    }

    @Test
    @DisplayName("Tạo bài tập Quiz thất bại khi Quiz chưa công bố (isPublished = false)")
    void testCreateAssignment_QuizTest_ThrowsWhenUnpublished() {
        UUID quizId = UUID.randomUUID();
        Quiz quiz = Quiz.builder()
                .quizId(quizId)
                .title("Trắc nghiệm Nháp")
                .isPublished(false)
                .createdBy(teacher)
                .build();

        CreateAssignmentRequest req = CreateAssignmentRequest.builder()
                .classId(classroomId)
                .title("Kiểm tra nháp")
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(quizId)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(2))
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(quizRepository.findById(quizId)).thenReturn(Optional.of(quiz));

        InvalidRequestException ex = assertThrows(InvalidRequestException.class, () ->
                teacherAssignmentService.createAssignment(req, teacherPrincipal));
        assertTrue(ex.getMessage().contains("chưa được công bố/phê duyệt"));
    }

    @Test
    @DisplayName("Tạo bài tập Quiz thất bại khi Quiz thuộc trường khác")
    void testCreateAssignment_QuizTest_ThrowsWhenDifferentSchool() {
        UUID otherSchoolId = UUID.randomUUID();
        School otherSchool = School.builder().id(otherSchoolId).name("Trường Khác").build();
        User otherTeacher = User.builder().uid(UUID.randomUUID()).school(otherSchool).build();

        UUID quizId = UUID.randomUUID();
        Quiz quiz = Quiz.builder()
                .quizId(quizId)
                .title("Quiz trường khác")
                .isPublished(true)
                .createdBy(otherTeacher)
                .build();

        CreateAssignmentRequest req = CreateAssignmentRequest.builder()
                .classId(classroomId)
                .title("Giao bài quiz trường khác")
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(quizId)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(2))
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(quizRepository.findById(quizId)).thenReturn(Optional.of(quiz));

        AccessDeniedException ex = assertThrows(AccessDeniedException.class, () ->
                teacherAssignmentService.createAssignment(req, teacherPrincipal));
        assertTrue(ex.getMessage().contains("không thuộc trường của bạn"));
    }

    @Test
    @DisplayName("Tạo bài tập Quiz thất bại khi bối cảnh của Quiz chưa công bố (học sinh không mở được quiz)")
    void testCreateAssignment_QuizTest_ThrowsWhenContextUnpublished() {
        UUID quizId = UUID.randomUUID();
        com.historytalk.entity.historicalContext.HistoricalContext draftContext =
                com.historytalk.entity.historicalContext.HistoricalContext.builder()
                        .contextId(UUID.randomUUID())
                        .isPublished(false)
                        .build();
        Quiz quiz = Quiz.builder()
                .quizId(quizId)
                .title("Quiz của bối cảnh nháp")
                .isPublished(true)
                .historicalContext(draftContext)
                .createdBy(teacher)
                .build();
        CreateAssignmentRequest req = CreateAssignmentRequest.builder()
                .classId(classroomId)
                .title("Giao quiz bối cảnh nháp")
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(quizId)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(2))
                .build();
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(quizRepository.findById(quizId)).thenReturn(Optional.of(quiz));

        InvalidRequestException ex = assertThrows(InvalidRequestException.class, () ->
                teacherAssignmentService.createAssignment(req, teacherPrincipal));
        assertEquals("Bối cảnh của bộ câu hỏi Quiz chưa được công bố hoặc đã bị xóa", ex.getMessage());
        verify(assignmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("Hủy/xóa bài tập chuyển status sang CANCELLED và set deletedAt")
    void testCancelAssignment_SetsCancelledStatusAndDeletedAtNow() {
        UUID assignmentId = UUID.randomUUID();
        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .classroom(classroom)
                .status(AssignmentStatus.ACTIVE)
                .deletedAt(null)
                .build();

        when(assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)).thenReturn(Optional.of(assignment));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId))
                .thenReturn(Optional.of(classroom));

        teacherAssignmentService.cancelAssignment(assignmentId, teacherPrincipal);

        assertEquals(AssignmentStatus.CANCELLED, assignment.getStatus());
        assertNotNull(assignment.getDeletedAt());
        verify(assignmentRepository).save(assignment);
    }

    @Test
    @DisplayName("Đóng bài tập (ACTIVE -> ARCHIVED) và mở lại bài tập (ARCHIVED -> ACTIVE) thành công")
    void testUpdateAssignment_ArchiveAndReopen_Success() {
        UUID assignmentId = UUID.randomUUID();
        UUID contextId = UUID.randomUUID();
        HistoricalContext context = HistoricalContext.builder().contextId(contextId).name("Trận Bạch Đằng").build();
        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .classroom(classroom)
                .title("Đọc Trận Bạch Đằng")
                .assignmentType(AssignmentType.CONTEXT_READING)
                .targetId(contextId)
                .status(AssignmentStatus.ACTIVE)
                .build();

        when(assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)).thenReturn(Optional.of(assignment));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(historicalContextRepository.findById(contextId)).thenReturn(Optional.of(context));
        when(assignmentRepository.save(any(Assignment.class))).thenAnswer(inv -> inv.getArgument(0));

        var archiveReq = com.historytalk.dto.assignment.UpdateAssignmentRequest.builder()
                .status(AssignmentStatus.ARCHIVED)
                .build();
        var archivedResp = teacherAssignmentService.updateAssignment(assignmentId, archiveReq, teacherPrincipal);
        assertEquals(AssignmentStatus.ARCHIVED, archivedResp.getStatus());

        var reopenReq = com.historytalk.dto.assignment.UpdateAssignmentRequest.builder()
                .status(AssignmentStatus.ACTIVE)
                .build();
        var reopenedResp = teacherAssignmentService.updateAssignment(assignmentId, reopenReq, teacherPrincipal);
        assertEquals(AssignmentStatus.ACTIVE, reopenedResp.getStatus());
    }

    @Test
    @DisplayName("Chặn chỉnh sửa hoặc mở lại bài tập đã bị hủy (CANCELLED)")
    void testUpdateAssignment_CancelledAssignment_ThrowsInvalidRequest() {
        UUID assignmentId = UUID.randomUUID();
        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .classroom(classroom)
                .status(AssignmentStatus.CANCELLED)
                .build();

        when(assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)).thenReturn(Optional.of(assignment));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));

        var req = com.historytalk.dto.assignment.UpdateAssignmentRequest.builder()
                .status(AssignmentStatus.ACTIVE)
                .build();

        assertThrows(InvalidRequestException.class, () ->
                teacherAssignmentService.updateAssignment(assignmentId, req, teacherPrincipal));
    }

    @Test
    @DisplayName("Giáo viên hủy bài do gian lận: set điểm về 0.00, lưu điểm gốc và cho phép khôi phục")
    void testInvalidateAndRestoreSubmission_Success() {
        UUID assignmentId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        User student = User.builder().uid(UUID.randomUUID()).fullName("Trần Minh B").studentCode("HS001").build();

        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .classroom(classroom)
                .status(AssignmentStatus.ACTIVE)
                .build();
        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(submissionId)
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.SUBMITTED)
                .score(new BigDecimal("8.50"))
                .tabSwitchCount(3)
                .totalAwaySeconds(42)
                .build();

        when(assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)).thenReturn(Optional.of(assignment));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(assignmentSubmissionRepository.findByIdAndAssignmentId(submissionId, assignmentId)).thenReturn(Optional.of(submission));
        when(userRepository.findById(teacherUid)).thenReturn(Optional.of(teacher));

        SubmissionItemResponse invalidated = teacherAssignmentService.invalidateSubmission(
                assignmentId,
                submissionId,
                InvalidateSubmissionRequest.builder().reason("Chuyển tab tra đáp án 3 lần").build(),
                teacherPrincipal);

        assertEquals(SubmissionStatus.INVALIDATED, invalidated.getStatus());
        assertEquals(new BigDecimal("0.00"), invalidated.getScore());
        assertEquals(new BigDecimal("8.50"), invalidated.getOriginalScore());
        assertEquals("Chuyển tab tra đáp án 3 lần", invalidated.getInvalidationReason());
        assertNotNull(invalidated.getInvalidatedAt());

        SubmissionItemResponse restored = teacherAssignmentService.restoreSubmission(assignmentId, submissionId, teacherPrincipal);
        assertEquals(SubmissionStatus.SUBMITTED, restored.getStatus());
        assertEquals(new BigDecimal("8.50"), restored.getScore());
        assertNull(restored.getOriginalScore());
        assertNull(restored.getInvalidatedAt());
    }

    @Test
    @DisplayName("Chặn hủy bài khi học sinh không có log vi phạm gian lận nào (tabSwitchCount = 0)")
    void testInvalidateSubmission_NoViolations_ThrowsInvalidRequest() {
        UUID assignmentId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        User student = User.builder().uid(UUID.randomUUID()).fullName("Lê Thị C").build();

        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .classroom(classroom)
                .status(AssignmentStatus.ACTIVE)
                .build();
        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(submissionId)
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.SUBMITTED)
                .score(new BigDecimal("9.00"))
                .tabSwitchCount(0)
                .totalAwaySeconds(0)
                .build();

        when(assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)).thenReturn(Optional.of(assignment));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(assignmentSubmissionRepository.findByIdAndAssignmentId(submissionId, assignmentId)).thenReturn(Optional.of(submission));

        assertThrows(InvalidRequestException.class, () ->
                teacherAssignmentService.invalidateSubmission(assignmentId, submissionId, null, teacherPrincipal));
    }

    @Test
    @DisplayName("Giáo viên xem lịch sử chi tiết các lần rời tab của học sinh")
    void testGetSubmissionAntiCheatLogs_Success() {
        UUID assignmentId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .classroom(classroom)
                .status(AssignmentStatus.ACTIVE)
                .build();
        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(submissionId)
                .assignment(assignment)
                .build();
        AssignmentAntiCheatLog logEntry = AssignmentAntiCheatLog.builder()
                .id(UUID.randomUUID())
                .submission(submission)
                .eventType(AntiCheatEventType.TAB_SWITCH)
                .leftAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(20))
                .returnedAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(5))
                .awayDurationSeconds(15)
                .build();

        when(assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)).thenReturn(Optional.of(assignment));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(assignmentSubmissionRepository.findByIdAndAssignmentId(submissionId, assignmentId)).thenReturn(Optional.of(submission));
        when(assignmentAntiCheatLogRepository.findBySubmissionIdOrderByLeftAtDesc(submissionId)).thenReturn(List.of(logEntry));

        List<AntiCheatEventLogResponse> logs = teacherAssignmentService.getSubmissionAntiCheatLogs(
                assignmentId, submissionId, teacherPrincipal);

        assertEquals(1, logs.size());
        assertEquals(15, logs.get(0).getAwayDurationSeconds());
        assertEquals(AntiCheatEventType.TAB_SWITCH, logs.get(0).getEventType());
    }

    @Test
    @DisplayName("Tạo bài tập AI_CHAT_ROLEPLAY: gán mặc định examQuestionCount = 5 nếu không truyền")
    void testCreateAssignment_AiChatRoleplay_DefaultExamQuestionCount() {
        UUID charId = UUID.randomUUID();
        Character character = Character.builder().characterId(charId).name("Ngô Quyền").isPublished(true).build();
        CreateAssignmentRequest req = CreateAssignmentRequest.builder()
                .classId(classroomId)
                .title("Đối thoại & Vấn đáp với Ngô Quyền")
                .assignmentType(AssignmentType.AI_CHAT_ROLEPLAY)
                .targetId(charId)
                .deadline(LocalDateTime.now().plusDays(3))
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(characterRepository.findById(charId)).thenReturn(Optional.of(character));
        when(userRepository.findById(teacherUid)).thenReturn(Optional.of(teacher));
        when(assignmentRepository.save(any(Assignment.class))).thenAnswer(inv -> {
            Assignment a = inv.getArgument(0);
            a.setId(UUID.randomUUID());
            return a;
        });
        when(classStudentRepository.findEnrolledStudentUids(classroomId)).thenReturn(List.of());

        TeacherAssignmentResponse resp = teacherAssignmentService.createAssignment(req, teacherPrincipal);
        assertEquals(5, resp.getMinRequirement());
        assertEquals(5, resp.getExamQuestionCount());
    }

    @Test
    @DisplayName("Tạo bài tập BATTLE_MAP_MEMORY: thành công khi bối cảnh có lược đồ mode=custom chấm được, chặn nếu chưa có")
    void testCreateAssignment_BattleMapMemory_Validation() {
        UUID ctxId = UUID.randomUUID();
        String gradableMap = """
                {"version":1,"mode":"custom","imageUrl":"https://ex.com/m.png","imageSource":"","factions":[{"id":"a","name":"Ta","color":"#c0392b"}],"symbols":[{"id":"s1","type":"infantry","factionId":"a","label":"","x":50,"y":50,"size":7,"rotation":0}]}
                """;
        HistoricalContext validCtx = HistoricalContext.builder().contextId(ctxId).name("Bạch Đằng").battleMap(gradableMap).build();

        CreateAssignmentRequest req = CreateAssignmentRequest.builder()
                .classId(classroomId)
                .title("Thử thách trí nhớ Bạch Đằng")
                .assignmentType(AssignmentType.BATTLE_MAP_MEMORY)
                .targetId(ctxId)
                .deadline(LocalDateTime.now().plusDays(3))
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(historicalContextRepository.findById(ctxId)).thenReturn(Optional.of(validCtx));
        when(userRepository.findById(teacherUid)).thenReturn(Optional.of(teacher));
        when(assignmentRepository.save(any(Assignment.class))).thenAnswer(inv -> {
            Assignment a = inv.getArgument(0);
            a.setId(UUID.randomUUID());
            return a;
        });
        when(classStudentRepository.findEnrolledStudentUids(classroomId)).thenReturn(List.of());

        TeacherAssignmentResponse resp = teacherAssignmentService.createAssignment(req, teacherPrincipal);
        assertEquals(AssignmentType.BATTLE_MAP_MEMORY, resp.getAssignmentType());
        assertEquals(100, resp.getMinRequirement());
        assertNull(resp.getExamQuestionCount());

        // Bối cảnh chỉ có mode=image -> bị chặn
        HistoricalContext nonGradable = HistoricalContext.builder()
                .contextId(ctxId).name("Không có ký hiệu")
                .battleMap("{\"version\":1,\"mode\":\"image\",\"imageUrl\":\"https://ex.com/m.png\",\"symbols\":[]}")
                .build();
        when(historicalContextRepository.findById(ctxId)).thenReturn(Optional.of(nonGradable));
        assertThrows(InvalidRequestException.class, () -> teacherAssignmentService.createAssignment(req, teacherPrincipal));
    }

    @Test
    @DisplayName("Tạo bài tập VISUAL_NOVEL_READING: thành công khi storyScript đã published (>1 node), chặn nếu draft")
    void testCreateAssignment_VisualNovelReading_Validation() {
        UUID ctxId = UUID.randomUUID();
        String publishedScript = """
                {"version":1,"title":"Kể chuyện","status":"published","nodes":[{"id":"s","type":"start"},{"id":"e","type":"end"}],"edges":[]}
                """;
        HistoricalContext validCtx = HistoricalContext.builder().contextId(ctxId).name("Hai Bà Trưng").storyScript(publishedScript).build();

        CreateAssignmentRequest req = CreateAssignmentRequest.builder()
                .classId(classroomId)
                .title("Đọc Visual Novel Hai Bà Trưng")
                .assignmentType(AssignmentType.VISUAL_NOVEL_READING)
                .targetId(ctxId)
                .deadline(LocalDateTime.now().plusDays(3))
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(historicalContextRepository.findById(ctxId)).thenReturn(Optional.of(validCtx));
        when(userRepository.findById(teacherUid)).thenReturn(Optional.of(teacher));
        when(assignmentRepository.save(any(Assignment.class))).thenAnswer(inv -> {
            Assignment a = inv.getArgument(0);
            a.setId(UUID.randomUUID());
            return a;
        });
        when(classStudentRepository.findEnrolledStudentUids(classroomId)).thenReturn(List.of());

        TeacherAssignmentResponse resp = teacherAssignmentService.createAssignment(req, teacherPrincipal);
        assertEquals(AssignmentType.VISUAL_NOVEL_READING, resp.getAssignmentType());
        assertEquals(30, resp.getMinRequirement());

        // Kịch bản bản nháp -> bị chặn
        HistoricalContext draftCtx = HistoricalContext.builder()
                .contextId(ctxId).name("Bản nháp")
                .storyScript("{\"version\":1,\"title\":\"Nháp\",\"status\":\"draft\",\"nodes\":[{\"id\":\"s\"},{\"id\":\"e\"}],\"edges\":[]}")
                .build();
        when(historicalContextRepository.findById(ctxId)).thenReturn(Optional.of(draftCtx));
        assertThrows(InvalidRequestException.class, () -> teacherAssignmentService.createAssignment(req, teacherPrincipal));
    }

    @Test
    @DisplayName("Tạo bài tập QUIZ_TEST: dùng timeLimitSeconds của assignment, không phụ thuộc bộ đề và không chặn deadline ngắn")
    void testQuizAssignment_UsesAssignmentTimeLimitAndAllowsShortDeadline() {
        UUID quizId = UUID.randomUUID();
        Quiz quiz = Quiz.builder().quizId(quizId).title("Kiểm tra 15 phút").isPublished(true).timeLimitSeconds(1800).build();

        CreateAssignmentRequest validReq = CreateAssignmentRequest.builder()
                .classId(classroomId)
                .title("Kiểm tra 1 phút Chiến dịch Điện Biên Phủ")
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(quizId)
                .timeLimitSeconds(60)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusSeconds(120))
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)).thenReturn(Optional.of(classroom));
        when(quizRepository.findById(quizId)).thenReturn(Optional.of(quiz));
        when(userRepository.findById(teacherUid)).thenReturn(Optional.of(teacher));
        when(assignmentRepository.save(any(Assignment.class))).thenAnswer(inv -> {
            Assignment a = inv.getArgument(0);
            if (a.getId() == null) a.setId(UUID.randomUUID());
            return a;
        });
        when(classStudentRepository.findEnrolledStudentUids(classroomId)).thenReturn(List.of());

        TeacherAssignmentResponse created = teacherAssignmentService.createAssignment(validReq, teacherPrincipal);
        assertEquals(60, created.getTimeLimitSeconds());

        // Bỏ trống timeLimitSeconds -> dùng mặc định 900s (không lấy 1800s từ quiz) và vẫn cho deadline cách 2 phút
        CreateAssignmentRequest defaultReq = CreateAssignmentRequest.builder()
                .classId(classroomId)
                .title("Kiểm tra mặc định")
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(quizId)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusSeconds(120))
                .build();
        TeacherAssignmentResponse createdDefault = teacherAssignmentService.createAssignment(defaultReq, teacherPrincipal);
        assertEquals(900, createdDefault.getTimeLimitSeconds());
    }

    @Test
    @DisplayName("Không thể giao bài tập mới cho lớp đã ARCHIVED")
    void testCreateAssignment_ArchivedClassroom_ThrowsInvalidRequest() {
        classroom.setStatus("ARCHIVED");
        CreateAssignmentRequest req = CreateAssignmentRequest.builder()
                .classId(classroomId)
                .title("Bài tập giao nhầm lớp cũ")
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(UUID.randomUUID())
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(2))
                .build();

        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId))
                .thenReturn(Optional.of(classroom));

        assertThrows(InvalidRequestException.class,
                () -> teacherAssignmentService.createAssignment(req, teacherPrincipal));
        verify(assignmentRepository, never()).save(any(Assignment.class));
    }

    @Test
    @DisplayName("Không thể mở lại bài tập sang ACTIVE khi lớp đã ARCHIVED")
    void testUpdateAssignment_ReopenInArchivedClassroom_ThrowsInvalidRequest() {
        classroom.setStatus("ARCHIVED");
        UUID assignmentId = UUID.randomUUID();
        Assignment archivedAssignment = Assignment.builder()
                .id(assignmentId)
                .classroom(classroom)
                .teacher(teacher)
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(UUID.randomUUID())
                .status(AssignmentStatus.ARCHIVED)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(2))
                .build();

        when(assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId))
                .thenReturn(Optional.of(archivedAssignment));
        when(classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId))
                .thenReturn(Optional.of(classroom));

        UpdateAssignmentRequest req = UpdateAssignmentRequest.builder()
                .status(AssignmentStatus.ACTIVE)
                .build();

        assertThrows(InvalidRequestException.class,
                () -> teacherAssignmentService.updateAssignment(assignmentId, req, teacherPrincipal));
        verify(assignmentRepository, never()).save(any(Assignment.class));
    }
}
