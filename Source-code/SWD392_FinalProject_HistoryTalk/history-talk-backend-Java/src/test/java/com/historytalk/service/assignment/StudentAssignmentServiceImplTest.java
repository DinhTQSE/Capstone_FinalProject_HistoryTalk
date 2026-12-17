package com.historytalk.service.assignment;

import com.historytalk.dto.assignment.AntiCheatSummaryResponse;
import com.historytalk.dto.assignment.LogAntiCheatEventRequest;
import com.historytalk.dto.assignment.ReadingHeartbeatRequest;
import com.historytalk.dto.assignment.ReadingHeartbeatResponse;
import com.historytalk.dto.assignment.StudentSubmissionResponse;
import com.historytalk.dto.assignment.SubmitAssignmentRequest;
import com.historytalk.entity.assignment.Assignment;
import com.historytalk.entity.assignment.AssignmentAntiCheatLog;
import com.historytalk.entity.assignment.AssignmentSubmission;
import com.historytalk.entity.character.Character;
import com.historytalk.entity.chat.ChatSession;
import com.historytalk.entity.chat.Message;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.AntiCheatEventType;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.ChatSessionMode;
import com.historytalk.entity.enums.ExamVerdict;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.quiz.Question;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.entity.quiz.QuizSession;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.repository.ChatSessionRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.MessageRepository;
import com.historytalk.repository.QuizSessionRepository;
import com.historytalk.repository.assignment.AssignmentAntiCheatLogRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import com.historytalk.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StudentAssignmentServiceImplTest {

    @Mock
    private AssignmentSubmissionRepository assignmentSubmissionRepository;
    @Mock
    private AssignmentAntiCheatLogRepository assignmentAntiCheatLogRepository;
    @Mock
    private ChatSessionRepository chatSessionRepository;
    @Mock
    private HistoricalContextRepository historicalContextRepository;
    @Mock
    private MessageRepository messageRepository;
    @Mock
    private QuizSessionRepository quizSessionRepository;
    @Mock
    private com.historytalk.repository.QuestionRepository questionRepository;
    @Mock
    private com.historytalk.repository.UserRepository userRepository;

    @Mock
    private com.historytalk.service.quiz.QuizService quizService;

    @InjectMocks
    private StudentAssignmentServiceImpl studentAssignmentService;

    private UUID studentUid;
    private UserPrincipal studentPrincipal;
    private UUID assignmentId;
    private User student;

    @BeforeEach
    void setUp() {
        studentUid = UUID.randomUUID();
        assignmentId = UUID.randomUUID();

        student = User.builder()
                .uid(studentUid)
                .role(com.historytalk.entity.enums.UserRole.SCHOOL_STUDENT)
                .fullName("Nguyễn Văn A")
                .build();
        studentPrincipal = new UserPrincipal(student);
    }

    @Test
    @DisplayName("Bắt đầu làm bài tập: chuyển NOT_STARTED sang IN_PROGRESS và ghi nhận startedAt")
    void testStartAssignment_Success() {
        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .status(AssignmentStatus.ACTIVE)
                .build();

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.NOT_STARTED)
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));

        StudentSubmissionResponse resp = studentAssignmentService.startAssignment(assignmentId, studentPrincipal);

        assertNotNull(resp);
        assertEquals(SubmissionStatus.IN_PROGRESS, resp.getStatus());
        assertNotNull(resp.getStartedAt());
        verify(assignmentSubmissionRepository, times(1)).save(submission);
    }

    @Test
    @DisplayName("Nộp bài AI Chat Roleplay (2 bước): Chat Bước 1 đạt chuẩn + Vấn đáp Bước 2 chấm 30% Chat + 70% Vấn đáp")
    void testSubmitAssignment_AiChatRoleplay_AutoGrading() {
        UUID characterId = UUID.randomUUID();
        UUID chatSessionId = UUID.randomUUID();
        UUID examSessionId = UUID.randomUUID();
        LocalDateTime examStart = LocalDateTime.now(ZoneOffset.UTC).minusMinutes(2);

        Character character = Character.builder().characterId(characterId).name("Trần Hưng Đạo").build();
        ChatSession chatSession = ChatSession.builder()
                .sessionId(chatSessionId)
                .character(character)
                .user(student)
                .mode(ChatSessionMode.CHAT)
                .build();
        ChatSession examSession = ChatSession.builder()
                .sessionId(examSessionId)
                .character(character)
                .user(student)
                .mode(ChatSessionMode.EXAM)
                .sourceSessionId(chatSessionId)
                .examQuestionCount(5)
                .createdAt(examStart)
                .build();

        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.AI_CHAT_ROLEPLAY)
                .targetId(characterId)
                .minRequirement(5)
                .examQuestionCount(5)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1))
                .status(AssignmentStatus.ACTIVE)
                .build();

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.IN_PROGRESS)
                .build();

        List<Message> examMessages = List.of(
                Message.builder().isFromAi(true).examVerdict(ExamVerdict.CORRECT).build(),
                Message.builder().isFromAi(true).examVerdict(ExamVerdict.CORRECT).build(),
                Message.builder().isFromAi(true).examVerdict(ExamVerdict.CORRECT).build(),
                Message.builder().isFromAi(true).examVerdict(ExamVerdict.PARTIAL).build(),
                Message.builder().isFromAi(true).examVerdict(ExamVerdict.PARTIAL).build()
        ); // 3*1 + 2*0.5 = 4.0 / 5 => 8.00 điểm

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(examSessionId, studentUid))
                .thenReturn(Optional.of(examSession));
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(chatSessionId, studentUid))
                .thenReturn(Optional.of(chatSession));
        when(messageRepository.countAiMessagesInSessionBefore(chatSessionId, examStart)).thenReturn(5L);
        when(messageRepository.findByChatSessionSessionIdOrderByTimestampAsc(examSessionId, false))
                .thenReturn(examMessages);

        SubmitAssignmentRequest req = SubmitAssignmentRequest.builder()
                .chatSessionId(chatSessionId)
                .examSessionId(examSessionId)
                .build();

        StudentSubmissionResponse resp = studentAssignmentService.submitAssignment(assignmentId, req, studentPrincipal);

        assertNotNull(resp);
        assertEquals(SubmissionStatus.SUBMITTED, resp.getStatus());
        assertEquals(5, resp.getMessageCount());
        assertEquals(chatSessionId, resp.getChatSessionId());
        assertEquals(examSessionId, resp.getExamSessionId());
        // 30% * 10.0 (Bước 1 Chat 5/5) + 70% * 8.0 (Bước 2 Vấn đáp 4/5) = 3.0 + 5.6 = 8.60
        assertEquals(new BigDecimal("8.60"), resp.getScore());
        assertEquals(new BigDecimal("8.00"), resp.getExamScore());
        assertEquals(3, resp.getExamCorrectCount());
        assertEquals(2, resp.getExamPartialCount());
        assertEquals(0, resp.getExamIncorrectCount());
        assertEquals(5, resp.getExamTotalQuestions());
        verify(assignmentSubmissionRepository, times(1)).save(submission);
    }

    @Test
    @DisplayName("Nộp bài Quiz: Lấy kết quả từ QuizSession và quy đổi về thang điểm 10")
    void testSubmitAssignment_QuizTest_AutoGrading() {
        UUID quizId = UUID.randomUUID();
        UUID quizSessionId = UUID.randomUUID();

        Quiz quiz = Quiz.builder()
                .quizId(quizId)
                .questions(List.of(
                        Question.builder().build(),
                        Question.builder().build(),
                        Question.builder().build(),
                        Question.builder().build(),
                        Question.builder().build()
                )) // 5 câu hỏi
                .build();

        QuizSession quizSession = QuizSession.builder()
                .sessionId(quizSessionId)
                .quiz(quiz)
                .user(student)
                .score(4.0f) // Đúng 4/5 câu -> 8.00 điểm
                .endTime(LocalDateTime.now(ZoneOffset.UTC))
                .build();

        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(quizId)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1))
                .status(AssignmentStatus.ACTIVE)
                .build();

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .quizSession(quizSession)
                .status(SubmissionStatus.IN_PROGRESS)
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));
        when(quizSessionRepository.findBySessionId(quizSessionId))
                .thenReturn(Optional.of(quizSession));

        SubmitAssignmentRequest req = SubmitAssignmentRequest.builder()
                .quizSessionId(quizSessionId)
                .build();

        StudentSubmissionResponse resp = studentAssignmentService.submitAssignment(assignmentId, req, studentPrincipal);

        assertNotNull(resp);
        assertEquals(SubmissionStatus.SUBMITTED, resp.getStatus());
        assertEquals(new BigDecimal("8.00"), resp.getScore());
    }

    @Test
    @DisplayName("Nộp bài Context Reading: Tính điểm theo thời gian đọc thực tế tích lũy qua heartbeat (kiểu Coursera)")
    void testSubmitAssignment_ContextReading_AutoGrading() {
        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.CONTEXT_READING)
                .minRequirement(60) // Tiêu chuẩn 60 giây
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1))
                .status(AssignmentStatus.ACTIVE)
                .build();

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .startedAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(120)) // Mở bài 120s nhưng chỉ focus đọc 45s
                .lastReadingHeartbeatAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(5))
                .readingDurationSeconds(40)
                .status(SubmissionStatus.IN_PROGRESS)
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));

        SubmitAssignmentRequest req = SubmitAssignmentRequest.builder()
                .finalActiveDeltaSeconds(5)
                .build();

        StudentSubmissionResponse resp = studentAssignmentService.submitAssignment(assignmentId, req, studentPrincipal);

        assertNotNull(resp);
        assertEquals(SubmissionStatus.SUBMITTED, resp.getStatus());
        assertEquals(45, resp.getReadingDurationSeconds());
        assertEquals(new BigDecimal("7.50"), resp.getScore());
    }

    @Test
    @DisplayName("Nộp bài sau deadline: tự động đánh dấu LATE_SUBMITTED")
    void testSubmitAssignment_LateSubmitted_WhenAfterDeadline() {
        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.CONTEXT_READING)
                .minRequirement(60)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).minusHours(2)) // Đã quá hạn 2 tiếng
                .status(AssignmentStatus.ACTIVE)
                .build();

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .startedAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(60))
                .status(SubmissionStatus.IN_PROGRESS)
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));

        StudentSubmissionResponse resp = studentAssignmentService.submitAssignment(assignmentId, null, studentPrincipal);

        assertNotNull(resp);
        assertEquals(SubmissionStatus.LATE_SUBMITTED, resp.getStatus());
    }

    @Test
    @DisplayName("Chặn nộp lại nếu bài đã có trạng thái SUBMITTED")
    void testSubmitAssignment_Throws_AlreadySubmitted() {
        Assignment assignment = Assignment.builder().id(assignmentId).status(AssignmentStatus.ACTIVE).build();
        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.SUBMITTED) // Đã nộp rồi
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));

        assertThrows(com.historytalk.exception.InvalidRequestException.class, () ->
                studentAssignmentService.submitAssignment(assignmentId, null, studentPrincipal));
    }

    @Test
    @DisplayName("Chặn nộp Quiz nếu phiên làm bài không thuộc về học sinh (Anti-cheat)")
    void testSubmitAssignment_QuizTest_Throws_NotOwner() {
        UUID otherStudentUid = UUID.randomUUID();
        User otherStudent = User.builder().uid(otherStudentUid).build();
        UUID quizId = UUID.randomUUID();
        UUID quizSessionId = UUID.randomUUID();

        Quiz quiz = Quiz.builder().quizId(quizId).build();
        QuizSession quizSession = QuizSession.builder()
                .sessionId(quizSessionId)
                .quiz(quiz)
                .user(otherStudent) // Thuộc học sinh khác!
                .endTime(LocalDateTime.now(ZoneOffset.UTC))
                .build();

        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(quizId)
                .status(AssignmentStatus.ACTIVE)
                .build();

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .quizSession(quizSession)
                .status(SubmissionStatus.IN_PROGRESS)
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));
        when(quizSessionRepository.findBySessionId(quizSessionId))
                .thenReturn(Optional.of(quizSession));

        SubmitAssignmentRequest req = SubmitAssignmentRequest.builder().quizSessionId(quizSessionId).build();

        assertThrows(org.springframework.security.access.AccessDeniedException.class, () ->
                studentAssignmentService.submitAssignment(assignmentId, req, studentPrincipal));
    }

    @Test
    @DisplayName("Nộp bài AI Chat Roleplay (2 bước) không cần truyền Request Body: Tự động lấy phiên Vấn đáp đã hoàn thành liên kết từ Chat")
    void testSubmitAssignment_AiChatRoleplay_WithoutRequestBody() {
        UUID characterId = UUID.randomUUID();
        UUID chatSessionId = UUID.randomUUID();
        UUID examSessionId = UUID.randomUUID();

        Character character = Character.builder().characterId(characterId).name("Trần Hưng Đạo").build();
        ChatSession chatSession = ChatSession.builder()
                .sessionId(chatSessionId)
                .character(character)
                .user(student)
                .mode(ChatSessionMode.CHAT)
                .build();
        ChatSession examSession = ChatSession.builder()
                .sessionId(examSessionId)
                .character(character)
                .user(student)
                .mode(ChatSessionMode.EXAM)
                .sourceSessionId(chatSessionId)
                .examQuestionCount(3)
                .build();

        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.AI_CHAT_ROLEPLAY)
                .targetId(characterId)
                .minRequirement(5)
                .examQuestionCount(3)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1))
                .status(AssignmentStatus.ACTIVE)
                .build();

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.IN_PROGRESS)
                .build();

        List<Message> examMessages = List.of(
                Message.builder().isFromAi(true).examVerdict(ExamVerdict.CORRECT).build(),
                Message.builder().isFromAi(true).examVerdict(ExamVerdict.CORRECT).build(),
                Message.builder().isFromAi(true).examVerdict(ExamVerdict.CORRECT).build()
        );

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));
        when(chatSessionRepository.findByUserAndCharacterAndMode(studentUid, characterId, ChatSessionMode.EXAM))
                .thenReturn(List.of(examSession));
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(chatSessionId, studentUid))
                .thenReturn(Optional.of(chatSession));
        when(messageRepository.countAiMessagesInSession(chatSessionId)).thenReturn(5L);
        when(messageRepository.findByChatSessionSessionIdOrderByTimestampAsc(examSessionId, false))
                .thenReturn(examMessages);

        StudentSubmissionResponse resp = studentAssignmentService.submitAssignment(assignmentId, null, studentPrincipal);

        assertNotNull(resp);
        assertEquals(SubmissionStatus.SUBMITTED, resp.getStatus());
        assertEquals(5, resp.getMessageCount());
        assertEquals(new BigDecimal("10.00"), resp.getScore());
        assertEquals(examSessionId, resp.getExamSessionId());
    }

    @Test
    @DisplayName("Nộp bài Quiz không cần truyền Request Body: Tự động lấy phiên làm bài hoàn thành điểm cao nhất")
    void testSubmitAssignment_QuizTest_WithoutRequestBody() {
        UUID quizId = UUID.randomUUID();
        UUID quizSessionId = UUID.randomUUID();

        Quiz quiz = Quiz.builder()
                .quizId(quizId)
                .questions(List.of(
                        Question.builder().build(),
                        Question.builder().build(),
                        Question.builder().build(),
                        Question.builder().build(),
                        Question.builder().build()
                ))
                .build();

        QuizSession quizSession = QuizSession.builder()
                .sessionId(quizSessionId)
                .quiz(quiz)
                .user(student)
                .score(4.0f)
                .endTime(LocalDateTime.now(ZoneOffset.UTC))
                .build();

        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(quizId)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1))
                .status(AssignmentStatus.ACTIVE)
                .build();

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .quizSession(quizSession)
                .status(SubmissionStatus.IN_PROGRESS)
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));

        StudentSubmissionResponse resp = studentAssignmentService.submitAssignment(assignmentId, null, studentPrincipal);

        assertNotNull(resp);
        assertEquals(SubmissionStatus.SUBMITTED, resp.getStatus());
        assertEquals(new BigDecimal("8.00"), resp.getScore());
    }

    @Test
    @DisplayName("Chặn nộp lại phiên chat Bước 1 đã được sử dụng cho bài tập khác")
    void testSubmitAssignment_AiChat_BlocksReusedChatSession() {
        UUID characterId = UUID.randomUUID();
        UUID chatSessionId = UUID.randomUUID();
        UUID examSessionId = UUID.randomUUID();

        Character character = new Character();
        character.setCharacterId(characterId);

        ChatSession chatSession = ChatSession.builder()
                .sessionId(chatSessionId)
                .character(character)
                .user(student)
                .mode(ChatSessionMode.CHAT)
                .build();
        ChatSession examSession = ChatSession.builder()
                .sessionId(examSessionId)
                .character(character)
                .user(student)
                .mode(ChatSessionMode.EXAM)
                .sourceSessionId(chatSessionId)
                .examQuestionCount(5)
                .build();

        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.AI_CHAT_ROLEPLAY)
                .targetId(characterId)
                .minRequirement(5)
                .examQuestionCount(5)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1))
                .status(AssignmentStatus.ACTIVE)
                .build();

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.IN_PROGRESS)
                .build();

        SubmitAssignmentRequest req = SubmitAssignmentRequest.builder()
                .chatSessionId(chatSessionId)
                .examSessionId(examSessionId)
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(examSessionId, studentUid))
                .thenReturn(Optional.of(examSession));
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(chatSessionId, studentUid))
                .thenReturn(Optional.of(chatSession));
        when(assignmentSubmissionRepository.existsByExamSessionIdAndStatusIn(eq(examSessionId), any()))
                .thenReturn(false);
        when(assignmentSubmissionRepository.existsByChatSessionIdAndStatusIn(eq(chatSessionId), any()))
                .thenReturn(true);

        assertThrows(InvalidRequestException.class, () ->
                studentAssignmentService.submitAssignment(assignmentId, req, studentPrincipal));
    }

    @Test
    @DisplayName("Auto-resolve AI Chat (2 bước) bỏ qua cặp phiên đã nộp ở bài khác và chọn cặp mới")
    void testSubmitAssignment_AiChat_AutoResolveSkipsSubmittedSession() {
        UUID characterId = UUID.randomUUID();
        UUID usedChatId = UUID.randomUUID();
        UUID usedExamId = UUID.randomUUID();
        UUID freshChatId = UUID.randomUUID();
        UUID freshExamId = UUID.randomUUID();

        Character character = new Character();
        character.setCharacterId(characterId);

        ChatSession usedExam = ChatSession.builder()
                .sessionId(usedExamId)
                .character(character)
                .user(student)
                .mode(ChatSessionMode.EXAM)
                .sourceSessionId(usedChatId)
                .examQuestionCount(3)
                .build();

        ChatSession freshChat = ChatSession.builder()
                .sessionId(freshChatId)
                .character(character)
                .user(student)
                .mode(ChatSessionMode.CHAT)
                .build();
        ChatSession freshExam = ChatSession.builder()
                .sessionId(freshExamId)
                .character(character)
                .user(student)
                .mode(ChatSessionMode.EXAM)
                .sourceSessionId(freshChatId)
                .examQuestionCount(3)
                .build();

        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.AI_CHAT_ROLEPLAY)
                .targetId(characterId)
                .minRequirement(3)
                .examQuestionCount(3)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1))
                .status(AssignmentStatus.ACTIVE)
                .build();

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.IN_PROGRESS)
                .build();

        List<Message> freshExamMsgs = List.of(
                Message.builder().isFromAi(true).examVerdict(ExamVerdict.CORRECT).build(),
                Message.builder().isFromAi(true).examVerdict(ExamVerdict.CORRECT).build(),
                Message.builder().isFromAi(true).examVerdict(ExamVerdict.CORRECT).build()
        );

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));
        when(chatSessionRepository.findByUserAndCharacterAndMode(studentUid, characterId, ChatSessionMode.EXAM))
                .thenReturn(List.of(usedExam, freshExam));
        when(assignmentSubmissionRepository.existsByExamSessionIdAndStatusIn(eq(usedExamId), any()))
                .thenReturn(true);
        when(assignmentSubmissionRepository.existsByExamSessionIdAndStatusIn(eq(freshExamId), any()))
                .thenReturn(false);
        when(assignmentSubmissionRepository.existsByChatSessionIdAndStatusIn(eq(freshChatId), any()))
                .thenReturn(false);
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(freshChatId, studentUid))
                .thenReturn(Optional.of(freshChat));
        when(messageRepository.countAiMessagesInSession(freshChatId)).thenReturn(3L);
        when(messageRepository.findByChatSessionSessionIdOrderByTimestampAsc(freshExamId, false))
                .thenReturn(freshExamMsgs);

        StudentSubmissionResponse resp = studentAssignmentService.submitAssignment(assignmentId, null, studentPrincipal);

        assertNotNull(resp);
        assertEquals(SubmissionStatus.SUBMITTED, resp.getStatus());
        assertEquals(3, resp.getMessageCount());
        assertEquals(new BigDecimal("10.00"), resp.getScore());
        assertEquals(freshChatId, submission.getChatSessionId());
        assertEquals(freshExamId, submission.getExamSessionId());
    }

    @Test
    @DisplayName("Bài tập đã đóng (ARCHIVED): chặn học sinh start/submit nhưng vẫn cho xem lại chi tiết bài đã nộp")
    void testArchivedAssignment_BlocksStartAndSubmit_AllowsViewDetail() {
        Classroom cls = Classroom.builder().id(UUID.randomUUID()).className("11A2").build();
        Assignment archivedAssignment = Assignment.builder()
                .id(assignmentId)
                .classroom(cls)
                .title("Bài tập đã đóng")
                .assignmentType(AssignmentType.CONTEXT_READING)
                .targetId(UUID.randomUUID())
                .status(AssignmentStatus.ARCHIVED)
                .build();

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(archivedAssignment)
                .student(student)
                .status(SubmissionStatus.SUBMITTED)
                .score(new BigDecimal("9.50"))
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));

        var detail = studentAssignmentService.getAssignmentDetail(assignmentId, studentPrincipal);
        assertEquals("Bài tập đã đóng", detail.getTitle());
        assertEquals(new BigDecimal("9.50"), detail.getScore());

        InvalidRequestException startEx = assertThrows(InvalidRequestException.class, () ->
                studentAssignmentService.startAssignment(assignmentId, studentPrincipal));
        assertTrue(startEx.getMessage().contains("đã đóng"));

        InvalidRequestException submitEx = assertThrows(InvalidRequestException.class, () ->
                studentAssignmentService.submitAssignment(assignmentId, null, studentPrincipal));
        assertTrue(submitEx.getMessage().contains("đã đóng"));
    }

    @Test
    @DisplayName("Bài tập đã hủy (CANCELLED): học sinh xem chi tiết sẽ nhận ResourceNotFoundException")
    void testCancelledAssignment_GetDetail_ThrowsNotFound() {
        Assignment cancelledAssignment = Assignment.builder()
                .id(assignmentId)
                .status(AssignmentStatus.CANCELLED)
                .build();

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(cancelledAssignment)
                .student(student)
                .status(SubmissionStatus.NOT_STARTED)
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));

        assertThrows(com.historytalk.exception.ResourceNotFoundException.class, () ->
                studentAssignmentService.getAssignmentDetail(assignmentId, studentPrincipal));
    }

    @Test
    @DisplayName("Chặn nộp bài AI Chat (2 bước) khi Bước 1 chưa đủ minRequirement lượt hỏi–đáp trước khi tạo Bước 2")
    void testSubmitAssignment_AiChat_BlocksWhenZeroRepliesAfterStudentQuestion() {
        UUID characterId = UUID.randomUUID();
        UUID chatSessionId = UUID.randomUUID();
        UUID examSessionId = UUID.randomUUID();
        LocalDateTime examStart = LocalDateTime.now(ZoneOffset.UTC);

        Character character = new Character();
        character.setCharacterId(characterId);

        ChatSession chatSession = ChatSession.builder()
                .sessionId(chatSessionId)
                .character(character)
                .user(student)
                .mode(ChatSessionMode.CHAT)
                .build();
        ChatSession examSession = ChatSession.builder()
                .sessionId(examSessionId)
                .character(character)
                .user(student)
                .mode(ChatSessionMode.EXAM)
                .sourceSessionId(chatSessionId)
                .examQuestionCount(5)
                .createdAt(examStart)
                .build();

        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.AI_CHAT_ROLEPLAY)
                .targetId(characterId)
                .minRequirement(3)
                .examQuestionCount(5)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1))
                .status(AssignmentStatus.ACTIVE)
                .build();

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.IN_PROGRESS)
                .build();

        SubmitAssignmentRequest req = SubmitAssignmentRequest.builder()
                .examSessionId(examSessionId)
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(examSessionId, studentUid))
                .thenReturn(Optional.of(examSession));
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(chatSessionId, studentUid))
                .thenReturn(Optional.of(chatSession));
        when(messageRepository.countAiMessagesInSessionBefore(chatSessionId, examStart)).thenReturn(1L);

        InvalidRequestException ex = assertThrows(InvalidRequestException.class, () ->
                studentAssignmentService.submitAssignment(assignmentId, req, studentPrincipal));
        assertTrue(ex.getMessage().contains("Bước 1 chưa đạt yêu cầu"));
    }

    @Test
    @DisplayName("Anti-cheat: Bỏ qua nếu rời tab <= 2 giây, ghi log + tổng thời gian nếu > 2 giây")
    void testLogAntiCheatEvent_GracePeriodAndLogging() {
        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.QUIZ_TEST)
                .status(AssignmentStatus.ACTIVE)
                .build();
        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.IN_PROGRESS)
                .tabSwitchCount(0)
                .totalAwaySeconds(0)
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));

        // 1. <= 2000ms: không dính log
        Instant leftShort = Instant.now().minusMillis(1800);
        AntiCheatSummaryResponse shortResp = studentAssignmentService.logAntiCheatEvent(
                assignmentId,
                LogAntiCheatEventRequest.builder()
                        .eventType(AntiCheatEventType.TAB_SWITCH)
                        .leftAt(leftShort)
                        .returnedAt(Instant.now())
                        .awayDurationMs(1800L)
                        .build(),
                studentPrincipal);

        assertFalse(shortResp.isLogged());
        assertEquals(0, shortResp.getTabSwitchCount());
        verify(assignmentAntiCheatLogRepository, never()).save(any());

        // 2. > 2000ms (8500ms -> 9s): dính log và cộng dồn
        Instant leftLong = Instant.now().minusMillis(8500);
        when(assignmentAntiCheatLogRepository.existsBySubmissionIdAndLeftAt(eq(submission.getId()), any()))
                .thenReturn(false);

        AntiCheatSummaryResponse longResp = studentAssignmentService.logAntiCheatEvent(
                assignmentId,
                LogAntiCheatEventRequest.builder()
                        .eventType(AntiCheatEventType.TAB_SWITCH)
                        .leftAt(leftLong)
                        .returnedAt(Instant.now())
                        .awayDurationMs(8500L)
                        .build(),
                studentPrincipal);

        assertTrue(longResp.isLogged());
        assertEquals(1, longResp.getTabSwitchCount());
        assertEquals(9, longResp.getTotalAwaySeconds());
        verify(assignmentAntiCheatLogRepository, times(1)).save(any(AssignmentAntiCheatLog.class));
    }

    @Test
    @DisplayName("Reading Heartbeat: Server giới hạn delta theo thời gian thực để chống giả mạo")
    void testRecordReadingHeartbeat_ServerVerifiesDelta() {
        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.CONTEXT_READING)
                .minRequirement(60)
                .status(AssignmentStatus.ACTIVE)
                .build();
        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.IN_PROGRESS)
                .startedAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(10))
                .readingDurationSeconds(0)
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));

        // Client cố gửi 999s dù mới bắt đầu 10s -> server cap <= 12s (10s + 2s buffer)
        ReadingHeartbeatResponse resp = studentAssignmentService.recordReadingHeartbeat(
                assignmentId,
                ReadingHeartbeatRequest.builder().activeDeltaSeconds(999).build(),
                studentPrincipal);

        assertTrue(resp.getReadingDurationSeconds() <= 12);
        assertTrue(resp.getReadingDurationSeconds() >= 10);
        assertNotNull(submission.getLastReadingHeartbeatAt());
    }

    @Test
    @DisplayName("Bài đã bị giáo viên hủy do gian lận (INVALIDATED): chặn start và submit lại")
    void testInvalidatedSubmission_BlocksStartAndSubmit() {
        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.QUIZ_TEST)
                .status(AssignmentStatus.ACTIVE)
                .build();
        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.INVALIDATED)
                .score(BigDecimal.ZERO)
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));

        assertThrows(InvalidRequestException.class, () ->
                studentAssignmentService.startAssignment(assignmentId, studentPrincipal));
        assertThrows(InvalidRequestException.class, () ->
                studentAssignmentService.submitAssignment(assignmentId, null, studentPrincipal));
    }

    @Test
    @DisplayName("AI Chat (2 bước): Chặn nộp phiên Vấn đáp đứng độc lập không có sourceSessionId (chống đi tắt bỏ Bước 1)")
    void testSubmitAssignment_AiChat_BlocksStandaloneExamWithoutSourceSession() {
        UUID characterId = UUID.randomUUID();
        UUID examSessionId = UUID.randomUUID();
        Character character = Character.builder().characterId(characterId).name("Ngô Quyền").build();
        ChatSession standaloneExam = ChatSession.builder()
                .sessionId(examSessionId)
                .character(character)
                .user(student)
                .mode(ChatSessionMode.EXAM)
                .sourceSessionId(null)
                .examQuestionCount(5)
                .build();

        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.AI_CHAT_ROLEPLAY)
                .targetId(characterId)
                .minRequirement(5)
                .examQuestionCount(5)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1))
                .status(AssignmentStatus.ACTIVE)
                .build();
        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.IN_PROGRESS)
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(examSessionId, studentUid))
                .thenReturn(Optional.of(standaloneExam));

        SubmitAssignmentRequest req = SubmitAssignmentRequest.builder().examSessionId(examSessionId).build();
        InvalidRequestException ex = assertThrows(InvalidRequestException.class, () ->
                studentAssignmentService.submitAssignment(assignmentId, req, studentPrincipal));
        assertTrue(ex.getMessage().contains("Bước 1"));
    }

    @Test
    @DisplayName("AI Chat (2 bước): Chặn nộp khi buổi Vấn đáp Bước 2 chưa trả lời xong hết câu hỏi")
    void testSubmitAssignment_AiChat_BlocksUnfinishedExam() {
        UUID characterId = UUID.randomUUID();
        UUID chatSessionId = UUID.randomUUID();
        UUID examSessionId = UUID.randomUUID();
        Character character = Character.builder().characterId(characterId).name("Ngô Quyền").build();
        ChatSession chatSession = ChatSession.builder()
                .sessionId(chatSessionId).character(character).user(student).mode(ChatSessionMode.CHAT).build();
        ChatSession examSession = ChatSession.builder()
                .sessionId(examSessionId).character(character).user(student).mode(ChatSessionMode.EXAM)
                .sourceSessionId(chatSessionId).examQuestionCount(5).build();

        Assignment assignment = Assignment.builder()
                .id(assignmentId).assignmentType(AssignmentType.AI_CHAT_ROLEPLAY).targetId(characterId)
                .minRequirement(3).examQuestionCount(5).deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1))
                .status(AssignmentStatus.ACTIVE).build();
        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID()).assignment(assignment).student(student).status(SubmissionStatus.IN_PROGRESS).build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(examSessionId, studentUid))
                .thenReturn(Optional.of(examSession));
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(chatSessionId, studentUid))
                .thenReturn(Optional.of(chatSession));
        when(messageRepository.countAiMessagesInSession(chatSessionId)).thenReturn(3L);
        when(messageRepository.findByChatSessionSessionIdOrderByTimestampAsc(examSessionId, false))
                .thenReturn(List.of(Message.builder().isFromAi(true).examVerdict(ExamVerdict.CORRECT).build()));

        SubmitAssignmentRequest req = SubmitAssignmentRequest.builder().examSessionId(examSessionId).build();
        InvalidRequestException ex = assertThrows(InvalidRequestException.class, () ->
                studentAssignmentService.submitAssignment(assignmentId, req, studentPrincipal));
        assertTrue(ex.getMessage().contains("chưa hoàn thành"));
    }

    @Test
    @DisplayName("Nộp bài BATTLE_MAP_MEMORY: Server tự chấm lược đồ hình học và quy đổi điểm thang 10")
    void testSubmitAssignment_BattleMapMemory_ServerGrading() {
        UUID contextId = UUID.randomUUID();
        String answerJson = """
                {
                  "version": 1,
                  "mode": "custom",
                  "imageUrl": "https://example.com/map.png",
                  "imageSource": "",
                  "factions": [{"id": "a", "name": "Ta", "color": "#c0392b"}],
                  "symbols": [{"id": "a1", "type": "infantry", "factionId": "a", "label": "", "x": 50, "y": 50, "size": 7, "rotation": 0}]
                }
                """;
        String attemptJson = """
                {
                  "version": 1,
                  "mode": "custom",
                  "imageUrl": "https://example.com/map.png",
                  "imageSource": "",
                  "factions": [{"id": "a", "name": "Ta", "color": "#c0392b"}],
                  "symbols": [{"id": "u1", "type": "infantry", "factionId": "a", "label": "", "x": 54, "y": 50, "size": 7, "rotation": 0}]
                }
                """;

        HistoricalContext ctx = HistoricalContext.builder().contextId(contextId).name("Bạch Đằng").battleMap(answerJson).build();
        Assignment assignment = Assignment.builder()
                .id(assignmentId).assignmentType(AssignmentType.BATTLE_MAP_MEMORY).targetId(contextId)
                .minRequirement(100).deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1)).status(AssignmentStatus.ACTIVE).build();
        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID()).assignment(assignment).student(student)
                .startedAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1)).status(SubmissionStatus.IN_PROGRESS).build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));
        when(historicalContextRepository.findById(contextId)).thenReturn(Optional.of(ctx));

        SubmitAssignmentRequest req = SubmitAssignmentRequest.builder()
                .battleMapAttempt(attemptJson)
                .battleMapAspect(1.0)
                .build();

        StudentSubmissionResponse resp = studentAssignmentService.submitAssignment(assignmentId, req, studentPrincipal);

        assertEquals(SubmissionStatus.SUBMITTED, resp.getStatus());
        assertEquals(new BigDecimal("50.00"), resp.getMapAccuracyPercent());
        assertEquals(new BigDecimal("5.00"), resp.getScore());
        assertNotNull(resp.getMapResult());
    }

    @Test
    @DisplayName("Nộp bài VISUAL_NOVEL_READING có câu hỏi checkpoint: 50% đọc hoàn thành + 50% quiz chấm server-side")
    void testSubmitAssignment_VisualNovelReading_WithQuizAndHeartbeat() {
        UUID contextId = UUID.randomUUID();
        String storyJson = """
                {
                  "version": 1,
                  "title": "Hịch Tướng Sĩ",
                  "narratorId": "c1",
                  "status": "published",
                  "nodes": [
                    {"id": "s", "type": "start", "data": {"kind": "start"}},
                    {"id": "n1", "type": "line", "data": {"kind": "line", "text": "Lời mở đầu"}},
                    {"id": "q1", "type": "quiz", "data": {"kind": "quiz", "correctId": "ans-1"}},
                    {"id": "q2", "type": "quiz", "data": {"kind": "quiz", "correctId": "ans-2"}},
                    {"id": "end1", "type": "end", "data": {"kind": "end", "title": "Hết"}}
                  ],
                  "edges": [
                    {"id": "e1", "source": "s", "sourceHandle": "next", "target": "n1"},
                    {"id": "e2", "source": "n1", "sourceHandle": "next", "target": "q1"},
                    {"id": "e3", "source": "q1", "sourceHandle": "correct", "target": "q2"},
                    {"id": "e4", "source": "q2", "sourceHandle": "correct", "target": "end1"}
                  ]
                }
                """;
        HistoricalContext ctx = HistoricalContext.builder().contextId(contextId).name("Bình Nguyên").storyScript(storyJson).build();
        Assignment assignment = Assignment.builder()
                .id(assignmentId).assignmentType(AssignmentType.VISUAL_NOVEL_READING).targetId(contextId)
                .minRequirement(30).deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1)).status(AssignmentStatus.ACTIVE).build();
        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID()).assignment(assignment).student(student)
                .startedAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(60))
                .lastReadingHeartbeatAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(5))
                .readingDurationSeconds(30) // Đủ 30/30s => completionScore = 10.0
                .status(SubmissionStatus.IN_PROGRESS).build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));
        when(historicalContextRepository.findById(contextId)).thenReturn(Optional.of(ctx));

        SubmitAssignmentRequest req = SubmitAssignmentRequest.builder()
                .visitedNodeIds(List.of("n1", "q1", "q2", "end1"))
                .storyQuizAnswers(java.util.Map.of("q1", "ans-1", "q2", "wrong")) // 1/2 => quizScore = 5.0
                .build();

        StudentSubmissionResponse resp = studentAssignmentService.submitAssignment(assignmentId, req, studentPrincipal);

        // Visual Novel có câu hỏi tương tác -> chấm 100% theo câu hỏi: 1/2 = 5.00
        assertEquals(SubmissionStatus.SUBMITTED, resp.getStatus());
        assertEquals(new BigDecimal("5.00"), resp.getScore());
        assertEquals(4, resp.getVnCompletedNodesCount());
        assertEquals(1, resp.getVnQuizCorrectCount());
        assertEquals(2, resp.getVnQuizTotalCount());
        assertEquals("end1", resp.getVnEndNodeId());
    }

    @Test
    @DisplayName("VISUAL_NOVEL_READING hỗ trợ gọi reading heartbeat")
    void testRecordReadingHeartbeat_AllowsVisualNovelReading() {
        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.VISUAL_NOVEL_READING)
                .minRequirement(30)
                .status(AssignmentStatus.ACTIVE)
                .build();
        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.IN_PROGRESS)
                .startedAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(15))
                .readingDurationSeconds(0)
                .build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));

        ReadingHeartbeatResponse resp = studentAssignmentService.recordReadingHeartbeat(
                assignmentId,
                ReadingHeartbeatRequest.builder().activeDeltaSeconds(10).build(),
                studentPrincipal);

        assertEquals(10, resp.getReadingDurationSeconds());
        assertEquals(30, resp.getMinRequirement());
    }

    @Test
    @DisplayName("QUIZ_TEST có timeLimitSeconds: chặn nộp phiên Quiz không có limitedTime hoặc vượt giới hạn, chấp nhận phiên đúng hạn")
    void testSubmitAssignment_QuizTest_EnforcesTimeLimitSeconds() {
        UUID quizId = UUID.randomUUID();
        UUID badSessionId = UUID.randomUUID();
        UUID goodSessionId = UUID.randomUUID();

        Quiz quiz = Quiz.builder().quizId(quizId).title("Kiểm tra 15 phút").timeLimitSeconds(900).build();
        Question q1 = Question.builder().questionId(UUID.randomUUID()).build();
        Question q2 = Question.builder().questionId(UUID.randomUUID()).build();

        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(quizId)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1))
                .status(AssignmentStatus.ACTIVE)
                .build();
        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(SubmissionStatus.IN_PROGRESS)
                .build();

        QuizSession unlimitedSession = QuizSession.builder()
                .sessionId(badSessionId)
                .quiz(quiz)
                .user(student)
                .limitedTime(null)
                .startTime(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(5))
                .endTime(LocalDateTime.now(ZoneOffset.UTC))
                .score(2.0f)
                .build();

        QuizSession timedSession = QuizSession.builder()
                .sessionId(goodSessionId)
                .quiz(quiz)
                .user(student)
                .limitedTime(900)
                .startTime(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(5))
                .endTime(LocalDateTime.now(ZoneOffset.UTC))
                .score(2.0f)
                .build();

        submission.setQuizSession(unlimitedSession);
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(submission));
        when(quizSessionRepository.findBySessionId(badSessionId)).thenReturn(Optional.of(unlimitedSession));

        // 1. Phiên không giới hạn thời gian -> bị chặn
        InvalidRequestException ex = assertThrows(InvalidRequestException.class, () ->
                studentAssignmentService.submitAssignment(
                        assignmentId,
                        SubmitAssignmentRequest.builder().quizSessionId(badSessionId).build(),
                        studentPrincipal));
        assertTrue(ex.getMessage().contains("giới hạn thời gian"));

        // 2. Phiên có limitedTime = 900 <= 900 -> nộp thành công
        submission.setQuizSession(timedSession);
        when(quizSessionRepository.findBySessionId(goodSessionId)).thenReturn(Optional.of(timedSession));
        when(questionRepository.findActiveByQuizId(quizId)).thenReturn(List.of(q1, q2));

        StudentSubmissionResponse resp = studentAssignmentService.submitAssignment(
                assignmentId,
                SubmitAssignmentRequest.builder().quizSessionId(goodSessionId).build(),
                studentPrincipal);
        assertEquals(SubmissionStatus.SUBMITTED, resp.getStatus());
        assertEquals(new BigDecimal("10.00"), resp.getScore());
    }

    // ── One quiz session per QUIZ_TEST assignment: leaving and coming back keeps the clock running ──

    private AssignmentSubmission quizSubmission(UUID quizId, QuizSession linked) {
        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(quizId)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1))
                .status(AssignmentStatus.ACTIVE)
                .build();
        return AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .student(student)
                .status(linked == null ? SubmissionStatus.NOT_STARTED : SubmissionStatus.IN_PROGRESS)
                .quizSession(linked)
                .build();
    }

    @Test
    @DisplayName("Mở bài kiểm tra lần đầu: tạo phiên mới, gắn vào bài nộp và chuyển sang IN_PROGRESS")
    void testOpenQuizSession_FirstOpen_CreatesAndLinksSession() {
        UUID quizId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AssignmentSubmission submission = quizSubmission(quizId, null);
        Quiz quiz = Quiz.builder().quizId(quizId).title("Kiểm tra").build();
        QuizSession created = QuizSession.builder().sessionId(sessionId).quiz(quiz).user(student)
                .startTime(LocalDateTime.now(ZoneOffset.UTC)).limitedTime(900).build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUidForUpdate(assignmentId, studentUid)).thenReturn(Optional.of(submission));
        when(quizService.startQuiz(eq(quizId.toString()), eq(studentUid), any()))
                .thenReturn(com.historytalk.dto.quiz.QuizStartResponse.builder()
                        .sessionId(sessionId.toString()).quizId(quizId.toString()).title("Kiểm tra").questions(List.of()).build());
        when(quizSessionRepository.findBySessionId(sessionId)).thenReturn(Optional.of(created));

        var resp = studentAssignmentService.openQuizSession(assignmentId, studentPrincipal);

        assertEquals(sessionId.toString(), resp.getSessionId());
        assertFalse(resp.isResumed());
        assertEquals(900, resp.getLimitedTime());
        assertEquals(created, submission.getQuizSession());
        assertEquals(SubmissionStatus.IN_PROGRESS, submission.getStatus());
        assertNotNull(submission.getStartedAt());
        verify(assignmentSubmissionRepository).save(submission);
    }

    @Test
    @DisplayName("Mở lại bài kiểm tra: trả lại đúng phiên cũ với giờ bắt đầu cũ, không tạo phiên mới")
    void testOpenQuizSession_Reopen_ReturnsSameSessionAndStartTime() {
        UUID quizId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        Quiz quiz = Quiz.builder().quizId(quizId).title("Kiểm tra").build();
        LocalDateTime startedAt = LocalDateTime.now(ZoneOffset.UTC).minusMinutes(4);
        QuizSession open = QuizSession.builder().sessionId(sessionId).quiz(quiz).user(student)
                .startTime(startedAt).limitedTime(900).build();
        AssignmentSubmission submission = quizSubmission(quizId, open);

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUidForUpdate(assignmentId, studentUid)).thenReturn(Optional.of(submission));
        when(quizService.resumeQuiz(sessionId, studentUid))
                .thenReturn(com.historytalk.dto.quiz.QuizStartResponse.builder()
                        .sessionId(sessionId.toString()).quizId(quizId.toString()).title("Kiểm tra").questions(List.of()).build());

        var resp = studentAssignmentService.openQuizSession(assignmentId, studentPrincipal);

        assertTrue(resp.isResumed());
        assertEquals(sessionId.toString(), resp.getSessionId());
        assertEquals(startedAt.toInstant(ZoneOffset.UTC).toEpochMilli(), resp.getStartedAtMs());
        verify(quizService, never()).startQuiz(any(), any(), any());
    }

    @Test
    @DisplayName("Mở lại khi đã quá giờ làm bài: báo hết thời gian, không cho làm lại")
    void testOpenQuizSession_TimeIsUp_Throws() {
        UUID quizId = UUID.randomUUID();
        Quiz quiz = Quiz.builder().quizId(quizId).title("Kiểm tra").build();
        QuizSession expired = QuizSession.builder().sessionId(UUID.randomUUID()).quiz(quiz).user(student)
                .startTime(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(20)).limitedTime(900).build();
        AssignmentSubmission submission = quizSubmission(quizId, expired);
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUidForUpdate(assignmentId, studentUid)).thenReturn(Optional.of(submission));

        InvalidRequestException ex = assertThrows(InvalidRequestException.class,
                () -> studentAssignmentService.openQuizSession(assignmentId, studentPrincipal));
        assertTrue(ex.getMessage().contains("hết thời gian"));
        verify(quizService, never()).startQuiz(any(), any(), any());
    }

    @Test
    @DisplayName("Nộp bài tập bằng một phiên quiz khác phiên đã gắn với bài tập: bị chặn")
    void testSubmitAssignment_QuizTest_OtherSessionThanLinked_Throws() {
        UUID quizId = UUID.randomUUID();
        Quiz quiz = Quiz.builder().quizId(quizId).title("Kiểm tra").build();
        QuizSession linked = QuizSession.builder().sessionId(UUID.randomUUID()).quiz(quiz).user(student)
                .startTime(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(30)).limitedTime(900).build();
        QuizSession fresh = QuizSession.builder().sessionId(UUID.randomUUID()).quiz(quiz).user(student)
                .startTime(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(2)).endTime(LocalDateTime.now(ZoneOffset.UTC))
                .limitedTime(900).score(1.0f).build();
        AssignmentSubmission submission = quizSubmission(quizId, linked);
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid)).thenReturn(Optional.of(submission));

        InvalidRequestException ex = assertThrows(InvalidRequestException.class, () ->
                studentAssignmentService.submitAssignment(
                        assignmentId, SubmitAssignmentRequest.builder().quizSessionId(fresh.getSessionId()).build(), studentPrincipal));
        assertTrue(ex.getMessage().contains("không phải lượt làm"));
        verify(assignmentSubmissionRepository, never()).save(any());
    }
}
