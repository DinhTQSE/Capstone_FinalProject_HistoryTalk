package com.historytalk.service.assignment;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.assignment.AntiCheatSummaryResponse;
import com.historytalk.dto.assignment.LogAntiCheatEventRequest;
import com.historytalk.dto.assignment.ReadingHeartbeatRequest;
import com.historytalk.dto.assignment.ReadingHeartbeatResponse;
import com.historytalk.dto.assignment.StudentAssignmentResponse;
import com.historytalk.dto.assignment.StudentSubmissionResponse;
import com.historytalk.dto.assignment.SubmitAssignmentRequest;
import com.historytalk.dto.quiz.QuizStartResponse;
import com.historytalk.entity.assignment.Assignment;
import com.historytalk.entity.assignment.AssignmentSubmission;
import com.historytalk.entity.character.Character;
import com.historytalk.entity.chat.ChatSession;
import com.historytalk.entity.chat.Message;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.ChatSessionMode;
import com.historytalk.entity.enums.ExamVerdict;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.entity.quiz.QuizSession;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.CharacterRepository;
import com.historytalk.repository.ChatSessionRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.MessageRepository;
import com.historytalk.repository.QuestionRepository;
import com.historytalk.repository.QuizRepository;
import com.historytalk.repository.QuizSessionRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.assignment.AssignmentAntiCheatLogRepository;
import com.historytalk.repository.assignment.AssignmentRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import com.historytalk.security.AuthenticatedPrincipal;
import com.historytalk.security.UserPrincipal;
import com.historytalk.service.quiz.QuizService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class StudentAssignmentServiceCoverageTest {

    @Mock private AssignmentRepository assignmentRepository;
    @Mock private AssignmentSubmissionRepository assignmentSubmissionRepository;
    @Mock private AssignmentAntiCheatLogRepository assignmentAntiCheatLogRepository;
    @Mock private UserRepository userRepository;
    @Mock private HistoricalContextRepository historicalContextRepository;
    @Mock private CharacterRepository characterRepository;
    @Mock private QuizRepository quizRepository;
    @Mock private QuestionRepository questionRepository;
    @Mock private QuizSessionRepository quizSessionRepository;
    @Mock private QuizService quizService;
    @Mock private MessageRepository messageRepository;
    @Mock private ChatSessionRepository chatSessionRepository;

    @InjectMocks
    private StudentAssignmentServiceImpl service;

    private UUID studentUid;
    private UUID assignmentId;
    private User student;
    private UserPrincipal principal;
    private Classroom classroom;

    @BeforeEach
    void setUp() {
        studentUid = UUID.randomUUID();
        assignmentId = UUID.randomUUID();
        student = User.builder().uid(studentUid).role(UserRole.SCHOOL_STUDENT).fullName("HS Test").build();
        principal = new UserPrincipal(student);
        classroom = Classroom.builder().id(UUID.randomUUID()).className("10A1").build();
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    // ==================== getMyAssignments & target title batch resolution ====================

    @Test
    void getMyAssignments_batchResolvesContextCharacterAndQuizTitles_andHandlesEmptyPage() {
        Pageable pageable = PageRequest.of(0, 10);
        UUID ctxId = UUID.randomUUID();
        UUID charId = UUID.randomUUID();
        UUID quizId = UUID.randomUUID();

        Assignment aCtx = Assignment.builder().id(UUID.randomUUID()).classroom(classroom).title("Đọc")
                .assignmentType(AssignmentType.CONTEXT_READING).targetId(ctxId)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).minusDays(1)).status(AssignmentStatus.ACTIVE).build();
        Assignment aChar = Assignment.builder().id(UUID.randomUUID()).classroom(classroom).title("Chat")
                .assignmentType(AssignmentType.AI_CHAT_ROLEPLAY).targetId(charId)
                .deadline(LocalDateTime.now(ZoneOffset.UTC).plusDays(1)).status(AssignmentStatus.ACTIVE).build();
        Assignment aQuiz = Assignment.builder().id(UUID.randomUUID()).classroom(classroom).title("Quiz")
                .assignmentType(AssignmentType.QUIZ_TEST).targetId(quizId)
                .status(AssignmentStatus.ACTIVE).build();

        AssignmentSubmission s1 = AssignmentSubmission.builder().id(UUID.randomUUID()).assignment(aCtx)
                .student(student).status(SubmissionStatus.NOT_STARTED).build();
        AssignmentSubmission s2 = AssignmentSubmission.builder().id(UUID.randomUUID()).assignment(aChar)
                .student(student).status(SubmissionStatus.IN_PROGRESS).tabSwitchCount(2).totalAwaySeconds(15).build();
        AssignmentSubmission s3 = AssignmentSubmission.builder().id(UUID.randomUUID()).assignment(aQuiz)
                .student(student).status(SubmissionStatus.SUBMITTED).build();

        when(assignmentSubmissionRepository.findStudentSubmissions(studentUid, classroom.getId(), null, pageable))
                .thenReturn(new PageImpl<>(List.of(s1, s2, s3), pageable, 3));
        when(historicalContextRepository.findAllById(List.of(ctxId)))
                .thenReturn(List.of(HistoricalContext.builder().contextId(ctxId).name("Bạch Đằng").build()));
        when(characterRepository.findAllById(List.of(charId)))
                .thenReturn(List.of(Character.builder().characterId(charId).name("Ngô Quyền").build()));
        when(quizRepository.findAllById(List.of(quizId)))
                .thenReturn(List.of(Quiz.builder().quizId(quizId).title("Kiểm tra 15p").timeLimitSeconds(900).build()));
        when(quizRepository.findById(quizId))
                .thenReturn(Optional.of(Quiz.builder().quizId(quizId).title("Kiểm tra 15p").timeLimitSeconds(900).build()));

        PaginatedResponse<StudentAssignmentResponse> resp =
                service.getMyAssignments(classroom.getId(), null, pageable, principal);

        assertThat(resp.getContent()).hasSize(3);
        assertThat(resp.getContent().get(0).getTargetTitle()).isEqualTo("Bạch Đằng");
        assertThat(resp.getContent().get(0).isExpired()).isTrue();
        assertThat(resp.getContent().get(1).getTargetTitle()).isEqualTo("Ngô Quyền");
        assertThat(resp.getContent().get(2).getTargetTitle()).isEqualTo("Kiểm tra 15p");
        assertThat(resp.getContent().get(2).getTimeLimitSeconds()).isEqualTo(900);

        // Empty page
        when(assignmentSubmissionRepository.findStudentSubmissions(studentUid, null, SubmissionStatus.SUBMITTED, pageable))
                .thenReturn(Page.empty(pageable));
        assertThat(service.getMyAssignments(null, SubmissionStatus.SUBMITTED, pageable, principal).getContent()).isEmpty();
    }

    @Test
    void getMyAssignments_batchTitleExceptionIsSwallowedGracefully() {
        Pageable pageable = PageRequest.of(0, 10);
        Assignment a = Assignment.builder().id(assignmentId).classroom(classroom).title("A")
                .assignmentType(AssignmentType.CONTEXT_READING).targetId(UUID.randomUUID()).build();
        AssignmentSubmission s = AssignmentSubmission.builder().id(UUID.randomUUID()).assignment(a)
                .student(student).status(SubmissionStatus.NOT_STARTED).build();

        when(assignmentSubmissionRepository.findStudentSubmissions(studentUid, null, null, pageable))
                .thenReturn(new PageImpl<>(List.of(s), pageable, 1));
        when(historicalContextRepository.findAllById(anyList())).thenThrow(new RuntimeException("DB error"));

        PaginatedResponse<StudentAssignmentResponse> resp = service.getMyAssignments(null, null, pageable, principal);
        assertThat(resp.getContent()).hasSize(1);
        assertThat(resp.getContent().get(0).getTargetTitle()).isNull();
    }

    // ==================== getAssignmentDetail & resolvePrincipal ====================

    @Test
    void getAssignmentDetail_resolvesCharacterAndQuizTitlesAndNullPrincipal() {
        UUID charId = UUID.randomUUID();
        Assignment aChar = Assignment.builder().id(assignmentId).classroom(classroom).title("Roleplay")
                .assignmentType(AssignmentType.AI_CHAT_ROLEPLAY).targetId(charId).status(AssignmentStatus.ACTIVE).build();
        AssignmentSubmission sub = AssignmentSubmission.builder().id(UUID.randomUUID()).assignment(aChar)
                .student(student).status(SubmissionStatus.IN_PROGRESS).build();

        setAuthPrincipal(studentUid, "SCHOOL_STUDENT");
        when(userRepository.findById(studentUid)).thenReturn(Optional.of(student));
        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(sub));
        when(characterRepository.findById(charId))
                .thenReturn(Optional.of(Character.builder().characterId(charId).name("Trần Hưng Đạo").build()));

        StudentAssignmentResponse detail = service.getAssignmentDetail(assignmentId, null);
        assertThat(detail.getTargetTitle()).isEqualTo("Trần Hưng Đạo");

        // Quiz title + repository exception swallowed
        UUID quizId = UUID.randomUUID();
        aChar.setAssignmentType(AssignmentType.QUIZ_TEST);
        aChar.setTargetId(quizId);
        when(quizRepository.findById(quizId)).thenThrow(new RuntimeException("err"));
        StudentAssignmentResponse quizDetail = service.getAssignmentDetail(assignmentId, principal);
        assertThat(quizDetail.getTargetTitle()).isNull();
        assertThat(quizDetail.getTimeLimitSeconds()).isNull();

        // Deleted assignment -> ResourceNotFoundException
        aChar.setDeletedAt(LocalDateTime.now(ZoneOffset.UTC));
        assertThatThrownBy(() -> service.getAssignmentDetail(assignmentId, principal))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void resolvePrincipal_unauthenticatedOrMissingUser_throwsAccessDenied() {
        // No auth
        assertThatThrownBy(() -> service.getAssignmentDetail(assignmentId, null))
                .isInstanceOf(AccessDeniedException.class);

        // User not found
        setAuthPrincipal(studentUid, "SCHOOL_STUDENT");
        when(userRepository.findById(studentUid)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getAssignmentDetail(assignmentId, null))
                .isInstanceOf(AccessDeniedException.class);
    }

    // ==================== startAssignment & openQuizSession ====================

    @Test
    void startAssignment_alreadyInProgressIsIdempotent_andCancelledThrows() {
        Assignment active = Assignment.builder().id(assignmentId).status(AssignmentStatus.ACTIVE).build();
        AssignmentSubmission sub = AssignmentSubmission.builder().id(UUID.randomUUID()).assignment(active)
                .student(student).status(SubmissionStatus.IN_PROGRESS)
                .mapResultJson("{invalid-json").build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(sub));

        StudentSubmissionResponse resp = service.startAssignment(assignmentId, principal);
        assertThat(resp.getStatus()).isEqualTo(SubmissionStatus.IN_PROGRESS);
        assertThat(resp.getMapResult()).isNull();
        verify(assignmentSubmissionRepository, never()).save(any());

        active.setStatus(AssignmentStatus.CANCELLED);
        assertThatThrownBy(() -> service.startAssignment(assignmentId, principal))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void openQuizSession_errorBranches() {
        UUID quizId = UUID.randomUUID();
        Assignment a = Assignment.builder().id(assignmentId).assignmentType(AssignmentType.CONTEXT_READING)
                .targetId(quizId).status(AssignmentStatus.ACTIVE).build();
        AssignmentSubmission sub = AssignmentSubmission.builder().id(UUID.randomUUID()).assignment(a)
                .student(student).status(SubmissionStatus.NOT_STARTED).build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(sub));

        // Not QUIZ_TEST
        assertThatThrownBy(() -> service.openQuizSession(assignmentId, principal))
                .isInstanceOf(InvalidRequestException.class);

        // Archived
        a.setAssignmentType(AssignmentType.QUIZ_TEST);
        a.setStatus(AssignmentStatus.ARCHIVED);
        assertThatThrownBy(() -> service.openQuizSession(assignmentId, principal))
                .isInstanceOf(InvalidRequestException.class);

        // Cancelled
        a.setStatus(AssignmentStatus.CANCELLED);
        assertThatThrownBy(() -> service.openQuizSession(assignmentId, principal))
                .isInstanceOf(InvalidRequestException.class);

        // Invalidated / Submitted
        a.setStatus(AssignmentStatus.ACTIVE);
        sub.setStatus(SubmissionStatus.INVALIDATED);
        assertThatThrownBy(() -> service.openQuizSession(assignmentId, principal))
                .isInstanceOf(InvalidRequestException.class);

        sub.setStatus(SubmissionStatus.SUBMITTED);
        assertThatThrownBy(() -> service.openQuizSession(assignmentId, principal))
                .isInstanceOf(InvalidRequestException.class);

        // Linked session already ended
        sub.setStatus(SubmissionStatus.IN_PROGRESS);
        sub.setQuizSession(QuizSession.builder().sessionId(UUID.randomUUID())
                .endTime(LocalDateTime.now(ZoneOffset.UTC)).build());
        assertThatThrownBy(() -> service.openQuizSession(assignmentId, principal))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Nộp lần làm trước");

        // First open but quizSessionRepository cannot find created session
        sub.setQuizSession(null);
        UUID newSessId = UUID.randomUUID();
        when(quizService.startQuiz(eq(quizId.toString()), eq(studentUid), any()))
                .thenReturn(QuizStartResponse.builder().sessionId(newSessId.toString()).quizId(quizId.toString()).build());
        when(quizSessionRepository.findBySessionId(newSessId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.openQuizSession(assignmentId, principal))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ==================== submitAssignment: QUIZ_TEST branches ====================

    @Test
    void submitAssignment_quizTest_linkedSessionAndErrors() {
        UUID quizId = UUID.randomUUID();
        UUID otherQuizId = UUID.randomUUID();
        Quiz quiz = Quiz.builder().quizId(quizId).title("Q").build();
        Quiz otherQuiz = Quiz.builder().quizId(otherQuizId).build();

        Assignment a = Assignment.builder().id(assignmentId).assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(quizId).status(AssignmentStatus.ACTIVE).build();
        AssignmentSubmission sub = AssignmentSubmission.builder().id(UUID.randomUUID()).assignment(a)
                .student(student).status(SubmissionStatus.IN_PROGRESS).build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(sub));

        // 1. Wrong quiz on provided session
        UUID sessId = UUID.randomUUID();
        QuizSession wrongQuizSession = QuizSession.builder().sessionId(sessId).user(student).quiz(otherQuiz)
                .endTime(LocalDateTime.now(ZoneOffset.UTC)).build();
        when(quizSessionRepository.findBySessionId(sessId)).thenReturn(Optional.of(wrongQuizSession));
        assertThatThrownBy(() -> service.submitAssignment(assignmentId,
                SubmitAssignmentRequest.builder().quizSessionId(sessId).build(), principal))
                .isInstanceOf(InvalidRequestException.class);

        // 2. Unfinished provided session
        QuizSession unfinished = QuizSession.builder().sessionId(sessId).user(student).quiz(quiz).endTime(null).build();
        when(quizSessionRepository.findBySessionId(sessId)).thenReturn(Optional.of(unfinished));
        assertThatThrownBy(() -> service.submitAssignment(assignmentId,
                SubmitAssignmentRequest.builder().quizSessionId(sessId).build(), principal))
                .isInstanceOf(InvalidRequestException.class);

        // 3. No request & no linked session & no completed sessions (with time limit)
        when(quizRepository.findById(quizId)).thenReturn(Optional.of(Quiz.builder().quizId(quizId).timeLimitSeconds(600).build()));
        when(quizSessionRepository.findCompletedByQuizAndUser(quizId, studentUid)).thenReturn(List.of());
        assertThatThrownBy(() -> service.submitAssignment(assignmentId, null, principal))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("giới hạn thời gian");

        // 4. Linked session incomplete when request == null
        sub.setQuizSession(unfinished);
        assertThatThrownBy(() -> service.submitAssignment(assignmentId, null, principal))
                .isInstanceOf(InvalidRequestException.class);

        // 5. Linked session completed when request == null ("Nộp lần làm trước") with 0 questions fallback
        QuizSession completedLinked = QuizSession.builder().sessionId(sessId).user(student).quiz(quiz)
                .endTime(LocalDateTime.now(ZoneOffset.UTC)).score(1.0f).build();
        sub.setQuizSession(completedLinked);
        when(questionRepository.findActiveByQuizId(quizId)).thenReturn(List.of());

        StudentSubmissionResponse resp = service.submitAssignment(assignmentId, null, principal);
        assertThat(resp.getStatus()).isEqualTo(SubmissionStatus.SUBMITTED);
        assertThat(resp.getScore()).isEqualByComparingTo(new BigDecimal("10.00"));
    }

    // ==================== submitAssignment: AI_CHAT_ROLEPLAY branches ====================

    @Test
    void submitAssignment_aiChatRoleplay_validationErrorsAndResolveByChatSessionId() {
        UUID charId = UUID.randomUUID();
        UUID chatId = UUID.randomUUID();
        UUID examId = UUID.randomUUID();
        Character targetChar = Character.builder().characterId(charId).name("Lý Thường Kiệt").build();
        Character otherChar = Character.builder().characterId(UUID.randomUUID()).name("Other").build();

        Assignment a = Assignment.builder().id(assignmentId).assignmentType(AssignmentType.AI_CHAT_ROLEPLAY)
                .targetId(charId).minRequirement(2).examQuestionCount(2).status(AssignmentStatus.ACTIVE).build();
        AssignmentSubmission sub = AssignmentSubmission.builder().id(UUID.randomUUID()).assignment(a)
                .student(student).status(SubmissionStatus.IN_PROGRESS).build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(sub));

        // 1. Exam session not found
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(examId, studentUid)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.submitAssignment(assignmentId,
                SubmitAssignmentRequest.builder().examSessionId(examId).build(), principal))
                .isInstanceOf(InvalidRequestException.class);

        // 2. Wrong mode (CHAT instead of EXAM)
        ChatSession badMode = ChatSession.builder().sessionId(examId).character(targetChar).mode(ChatSessionMode.CHAT).build();
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(examId, studentUid)).thenReturn(Optional.of(badMode));
        assertThatThrownBy(() -> service.submitAssignment(assignmentId,
                SubmitAssignmentRequest.builder().examSessionId(examId).build(), principal))
                .isInstanceOf(InvalidRequestException.class);

        // 3. Wrong character on exam
        ChatSession wrongCharExam = ChatSession.builder().sessionId(examId).character(otherChar).mode(ChatSessionMode.EXAM).build();
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(examId, studentUid)).thenReturn(Optional.of(wrongCharExam));
        assertThatThrownBy(() -> service.submitAssignment(assignmentId,
                SubmitAssignmentRequest.builder().examSessionId(examId).build(), principal))
                .isInstanceOf(InvalidRequestException.class);

        // 4. Request chatSessionId mismatches exam.sourceSessionId
        ChatSession goodExam = ChatSession.builder().sessionId(examId).character(targetChar).mode(ChatSessionMode.EXAM)
                .sourceSessionId(chatId).examQuestionCount(2).build();
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(examId, studentUid)).thenReturn(Optional.of(goodExam));
        assertThatThrownBy(() -> service.submitAssignment(assignmentId,
                SubmitAssignmentRequest.builder().examSessionId(examId).chatSessionId(UUID.randomUUID()).build(), principal))
                .isInstanceOf(InvalidRequestException.class);

        // 5. Auto-resolve with no candidates
        when(chatSessionRepository.findByUserAndCharacterAndMode(studentUid, charId, ChatSessionMode.EXAM))
                .thenReturn(List.of());
        assertThatThrownBy(() -> service.submitAssignment(assignmentId, null, principal))
                .isInstanceOf(InvalidRequestException.class);

        // 6. Resolve via chatSessionId only (examSessionId == null) -> succeeds with INCORRECT + CORRECT verdicts
        ChatSession goodChat = ChatSession.builder().sessionId(chatId).character(targetChar).mode(ChatSessionMode.CHAT).build();
        when(chatSessionRepository.findActiveBySessionIdAndUserUid(chatId, studentUid)).thenReturn(Optional.of(goodChat));
        when(chatSessionRepository.findByUserAndCharacterAndMode(studentUid, charId, ChatSessionMode.EXAM))
                .thenReturn(List.of(goodExam));
        when(messageRepository.countAiMessagesInSession(chatId)).thenReturn(2L);
        when(messageRepository.findByChatSessionSessionIdOrderByTimestampAsc(examId, false))
                .thenReturn(List.of(
                        Message.builder().examVerdict(null).build(),
                        Message.builder().examVerdict(ExamVerdict.CORRECT).build(),
                        Message.builder().examVerdict(ExamVerdict.INCORRECT).build()
                ));

        StudentSubmissionResponse resp = service.submitAssignment(assignmentId,
                SubmitAssignmentRequest.builder().chatSessionId(chatId).build(), principal);

        assertThat(resp.getStatus()).isEqualTo(SubmissionStatus.SUBMITTED);
        assertThat(resp.getExamCorrectCount()).isEqualTo(1);
        assertThat(resp.getExamIncorrectCount()).isEqualTo(1);
        assertThat(resp.getScore()).isEqualByComparingTo(new BigDecimal("6.50")); // 0.3*10 + 0.7*5
    }

    // ==================== submitAssignment: BATTLE_MAP_MEMORY & VISUAL_NOVEL_READING ====================

    @Test
    void submitAssignment_battleMapNotStarted_andVisualNovelWithoutQuiz() {
        UUID ctxId = UUID.randomUUID();
        Assignment mapAssign = Assignment.builder().id(assignmentId).assignmentType(AssignmentType.BATTLE_MAP_MEMORY)
                .targetId(ctxId).status(AssignmentStatus.ACTIVE).build();
        AssignmentSubmission sub = AssignmentSubmission.builder().id(UUID.randomUUID()).assignment(mapAssign)
                .student(student).startedAt(null).status(SubmissionStatus.NOT_STARTED).build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(sub));

        // BATTLE_MAP_MEMORY requires startedAt != null
        assertThatThrownBy(() -> service.submitAssignment(assignmentId, null, principal))
                .isInstanceOf(InvalidRequestException.class);

        // VISUAL_NOVEL_READING without quiz nodes, null startedAt, null minRequirement (defaults to 30s)
        String storyNoQuiz = """
                {
                  "version": 1,
                  "title": "VN",
                  "narratorId": "c1",
                  "status": "published",
                  "nodes": [
                    {"id": "s", "type": "start", "data": {"kind": "start"}},
                    {"id": "n1", "type": "line", "data": {"kind": "line", "text": "Hi"}},
                    {"id": "end1", "type": "end", "data": {"kind": "end", "title": "End"}}
                  ],
                  "edges": [
                    {"id": "e1", "source": "s", "sourceHandle": "next", "target": "n1"},
                    {"id": "e2", "source": "n1", "sourceHandle": "next", "target": "end1"}
                  ]
                }
                """;
        mapAssign.setAssignmentType(AssignmentType.VISUAL_NOVEL_READING);
        mapAssign.setMinRequirement(null);
        sub.setReadingDurationSeconds(15);
        when(historicalContextRepository.findById(ctxId))
                .thenReturn(Optional.of(HistoricalContext.builder().contextId(ctxId).storyScript(storyNoQuiz).build()));

        StudentSubmissionResponse vnResp = service.submitAssignment(assignmentId,
                SubmitAssignmentRequest.builder()
                        .finalActiveDeltaSeconds(5)
                        .visitedNodeIds(List.of("n1", "end1"))
                        .build(),
                principal);

        assertThat(vnResp.getStatus()).isEqualTo(SubmissionStatus.SUBMITTED);
        assertThat(vnResp.getVnQuizTotalCount()).isEqualTo(0);
        assertThat(vnResp.getVnEndNodeId()).isEqualTo("end1");
    }

    // ==================== logAntiCheatEvent & recordReadingHeartbeat ====================

    @Test
    void logAntiCheatEvent_duplicateEventAndDefaultEventTypeAndCancelled() {
        Assignment a = Assignment.builder().id(assignmentId).status(AssignmentStatus.ACTIVE).build();
        AssignmentSubmission sub = AssignmentSubmission.builder().id(UUID.randomUUID()).assignment(a)
                .student(student).status(SubmissionStatus.IN_PROGRESS).build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(sub));

        Instant leftAt = Instant.now().minusSeconds(10);

        // Duplicate event -> logged = false
        when(assignmentAntiCheatLogRepository.existsBySubmissionIdAndLeftAt(eq(sub.getId()), any())).thenReturn(true);
        AntiCheatSummaryResponse dupResp = service.logAntiCheatEvent(assignmentId,
                LogAntiCheatEventRequest.builder().leftAt(leftAt).awayDurationMs(5000L).build(), principal);
        assertThat(dupResp.isLogged()).isFalse();

        // Non-duplicate with null eventType & null returnedAt -> logged = true
        when(assignmentAntiCheatLogRepository.existsBySubmissionIdAndLeftAt(eq(sub.getId()), any())).thenReturn(false);
        AntiCheatSummaryResponse okResp = service.logAntiCheatEvent(assignmentId,
                LogAntiCheatEventRequest.builder().leftAt(leftAt).returnedAt(null).eventType(null).awayDurationMs(4000L).build(),
                principal);
        assertThat(okResp.isLogged()).isTrue();
        assertThat(okResp.getTabSwitchCount()).isEqualTo(1);
        assertThat(okResp.getTotalAwaySeconds()).isEqualTo(4);

        // Cancelled assignment -> InvalidRequestException
        a.setStatus(AssignmentStatus.CANCELLED);
        assertThatThrownBy(() -> service.logAntiCheatEvent(assignmentId, null, principal))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void recordReadingHeartbeat_validationErrorsAndZeroDelta() {
        Assignment a = Assignment.builder().id(assignmentId).assignmentType(AssignmentType.QUIZ_TEST)
                .status(AssignmentStatus.ACTIVE).build();
        AssignmentSubmission sub = AssignmentSubmission.builder().id(UUID.randomUUID()).assignment(a)
                .student(student).status(SubmissionStatus.IN_PROGRESS).build();

        when(assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid))
                .thenReturn(Optional.of(sub));

        // Wrong type (QUIZ_TEST)
        assertThatThrownBy(() -> service.recordReadingHeartbeat(assignmentId,
                ReadingHeartbeatRequest.builder().activeDeltaSeconds(5).build(), principal))
                .isInstanceOf(InvalidRequestException.class);

        // Archived
        a.setAssignmentType(AssignmentType.CONTEXT_READING);
        a.setStatus(AssignmentStatus.ARCHIVED);
        assertThatThrownBy(() -> service.recordReadingHeartbeat(assignmentId, null, principal))
                .isInstanceOf(InvalidRequestException.class);

        // Invalidated & NOT_STARTED
        a.setStatus(AssignmentStatus.ACTIVE);
        sub.setStatus(SubmissionStatus.INVALIDATED);
        assertThatThrownBy(() -> service.recordReadingHeartbeat(assignmentId, null, principal))
                .isInstanceOf(InvalidRequestException.class);

        sub.setStatus(SubmissionStatus.NOT_STARTED);
        assertThatThrownBy(() -> service.recordReadingHeartbeat(assignmentId, null, principal))
                .isInstanceOf(InvalidRequestException.class);

        // Valid IN_PROGRESS with zero delta and null startedAt
        sub.setStatus(SubmissionStatus.IN_PROGRESS);
        sub.setStartedAt(null);
        ReadingHeartbeatResponse resp = service.recordReadingHeartbeat(assignmentId,
                ReadingHeartbeatRequest.builder().activeDeltaSeconds(0).build(), principal);
        assertThat(resp.getReadingDurationSeconds()).isEqualTo(0);
        assertThat(resp.getMinRequirement()).isEqualTo(5);
        assertThat(sub.getLastReadingHeartbeatAt()).isNotNull();
    }

    private void setAuthPrincipal(UUID uid, String role) {
        AuthenticatedPrincipal ap = new AuthenticatedPrincipal("hs@school.edu", uid.toString(), role);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(ap, null, List.of()));
    }
}
