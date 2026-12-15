package com.historytalk.service.quiz;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.quiz.AnswerDetailRequest;
import com.historytalk.dto.quiz.CreateQuizRequest;
import com.historytalk.dto.quiz.QuestionBankResponse;
import com.historytalk.dto.quiz.QuestionRequest;
import com.historytalk.dto.quiz.QuizCustomerResponse;
import com.historytalk.dto.quiz.QuizHistoryResponse;
import com.historytalk.dto.quiz.QuizSessionDetailResponse;
import com.historytalk.dto.quiz.QuizStaffResponse;
import com.historytalk.dto.quiz.QuizStartResponse;
import com.historytalk.dto.quiz.QuizSubmitRequest;
import com.historytalk.dto.quiz.QuizSubmitResponse;
import com.historytalk.dto.quiz.UpdateQuizRequest;
import com.historytalk.dto.quiz.quizdata.FillInBlankAnswerData;
import com.historytalk.dto.quiz.quizdata.FillInBlankQuestionData;
import com.historytalk.dto.quiz.quizdata.MatchingAnswerData;
import com.historytalk.dto.quiz.quizdata.MatchingItem;
import com.historytalk.dto.quiz.quizdata.MatchingPair;
import com.historytalk.dto.quiz.quizdata.MatchingQuestionData;
import com.historytalk.dto.quiz.quizdata.MultipleChoiceAnswerData;
import com.historytalk.dto.quiz.quizdata.MultipleChoiceQuestionData;
import com.historytalk.dto.quiz.quizdata.QuestionOption;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.ContentScope;
import com.historytalk.entity.enums.ContentStatus;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.EventEra;
import com.historytalk.entity.enums.QuestType;
import com.historytalk.entity.enums.QuestionDifficulty;
import com.historytalk.entity.enums.QuestionType;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.quiz.Question;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.entity.quiz.QuizAnswerDetail;
import com.historytalk.entity.quiz.QuizQuestion;
import com.historytalk.entity.quiz.QuizQuestionId;
import com.historytalk.entity.quiz.QuizSession;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.ClassLocalContentRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.QuestionRepository;
import com.historytalk.repository.QuizAnswerDetailRepository;
import com.historytalk.repository.QuizQuestionRepository;
import com.historytalk.repository.QuizRepository;
import com.historytalk.repository.QuizSessionRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.security.AuthenticatedPrincipal;
import com.historytalk.service.common.CascadeSoftDeleteHelper;
import com.historytalk.service.gamification.GamificationService;
import com.historytalk.service.quiz.csv.QuizCsvFileReader;
import com.historytalk.service.quiz.csv.QuizCsvRowParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class QuizServiceCoverageTest {

    @Mock private QuizRepository quizRepository;
    @Mock private QuestionRepository questionRepository;
    @Mock private QuizSessionRepository quizSessionRepository;
    @Mock private QuizAnswerDetailRepository quizAnswerDetailRepository;
    @Mock private UserRepository userRepository;
    @Mock private HistoricalContextRepository historicalContextRepository;
    @Mock private GamificationService gamificationService;
    @Mock private QuizQuestionRepository quizQuestionRepository;
    @Mock private QuestionDataValidator questionDataValidator;
    @Mock private QuizCsvFileReader quizCsvFileReader;
    @Mock private QuizCsvRowParser quizCsvRowParser;
    @Mock private ClassLocalContentRepository classLocalContentRepository;
    @Mock private ClassStudentRepository classStudentRepository;
    @Mock private CascadeSoftDeleteHelper cascadeSoftDeleteHelper;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private QuizServiceImpl quizService;

    @BeforeEach
    void setUp() {
        quizService = new QuizServiceImpl(
                quizRepository,
                questionRepository,
                quizSessionRepository,
                quizAnswerDetailRepository,
                userRepository,
                historicalContextRepository,
                objectMapper,
                gamificationService,
                quizQuestionRepository,
                questionDataValidator,
                quizCsvFileReader,
                quizCsvRowParser
        );
        ReflectionTestUtils.setField(quizService, "classLocalContentRepository", classLocalContentRepository);
        ReflectionTestUtils.setField(quizService, "classStudentRepository", classStudentRepository);
        ReflectionTestUtils.setField(quizService, "cascadeSoftDeleteHelper", cascadeSoftDeleteHelper);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // ==================== Customer: getAllQuizzesForCustomer ====================

    @Test
    void getAllQuizzesForCustomer_withValidContextAndUser_returnsMappedQuizzesWithPlayCounts() {
        UUID schoolId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID contextId = UUID.randomUUID();
        School school = School.builder().id(schoolId).build();
        User student = User.builder().uid(userId).role(UserRole.SCHOOL_STUDENT).school(school).build();
        HistoricalContext ctx = HistoricalContext.builder()
                .contextId(contextId).name("Bạch Đằng").era(EventEra.ANCIENT)
                .school(school).contentScope(ContentScope.SCHOOL_WIDE).build();
        Quiz quiz = Quiz.builder()
                .quizId(UUID.randomUUID()).title("Quiz Bạch Đằng").historicalContext(ctx)
                .isPublished(true).timeLimitSeconds(600).build();

        when(userRepository.findById(userId)).thenReturn(Optional.of(student));
        when(quizRepository.findAllActiveForCustomer("bạch", contextId, schoolId)).thenReturn(List.of(quiz));
        when(quizSessionRepository.countCompletedByQuizIdsAndUser(List.of(quiz.getQuizId()), userId))
                .thenReturn(List.<Object[]>of(new Object[]{quiz.getQuizId(), 3L}));

        List<QuizCustomerResponse> result = quizService.getAllQuizzesForCustomer("  bạch ", contextId.toString(), userId);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getQuizId()).isEqualTo(quiz.getQuizId().toString());
        assertThat(result.get(0).getEra()).isEqualTo("ANCIENT");
        assertThat(result.get(0).getPlayCount()).isEqualTo(3);
        assertThat(result.get(0).getContextTitle()).isEqualTo("Bạch Đằng");
        assertThat(result.get(0).getTimeLimitSeconds()).isEqualTo(600);
    }

    @Test
    void getAllQuizzesForCustomer_invalidContextIdAndNullUser_returnsEmptyWhenNoMatches() {
        when(quizRepository.findAllActiveForCustomer(isNull(), isNull(), isNull())).thenReturn(List.of());

        List<QuizCustomerResponse> result = quizService.getAllQuizzesForCustomer("   ", "not-a-uuid", null);

        assertThat(result).isEmpty();
    }

    @Test
    void getAllQuizzesForCustomer_classOnlyScope_enforcesVisibilityPerRole() {
        UUID schoolId = UUID.randomUUID();
        UUID classId = UUID.randomUUID();
        School school = School.builder().id(schoolId).build();
        User creatorTeacher = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(school).build();
        User otherTeacher = User.builder().uid(UUID.randomUUID()).role(UserRole.TEACHER).school(school).build();
        User schoolAdmin = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_ADMIN).school(school).build();
        User enrolledStudent = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_STUDENT).school(school).build();
        User unenrolledStudent = User.builder().uid(UUID.randomUUID()).role(UserRole.SCHOOL_STUDENT).school(school).build();

        HistoricalContext classOnlyCtx = HistoricalContext.builder()
                .contextId(UUID.randomUUID()).name("Lớp 10A1").school(school)
                .contentScope(ContentScope.CLASS_ONLY).createdBy(creatorTeacher).build();
        Quiz classOnlyQuiz = Quiz.builder()
                .quizId(UUID.randomUUID()).title("Class Quiz").historicalContext(classOnlyCtx).isPublished(true).build();

        when(quizRepository.findAllActiveForCustomer(isNull(), isNull(), eq(schoolId))).thenReturn(List.of(classOnlyQuiz));
        when(quizRepository.findAllActiveForCustomer(isNull(), isNull(), isNull())).thenReturn(List.of(classOnlyQuiz));
        when(quizSessionRepository.countCompletedByQuizIdsAndUser(anyList(), any())).thenReturn(List.of());

        // Anonymous viewer -> hidden
        assertThat(quizService.getAllQuizzesForCustomer(null, null, null)).isEmpty();

        // School Admin -> visible
        when(userRepository.findById(schoolAdmin.getUid())).thenReturn(Optional.of(schoolAdmin));
        assertThat(quizService.getAllQuizzesForCustomer(null, null, schoolAdmin.getUid())).hasSize(1);

        // Creator Teacher -> visible; Other Teacher -> hidden
        when(userRepository.findById(creatorTeacher.getUid())).thenReturn(Optional.of(creatorTeacher));
        assertThat(quizService.getAllQuizzesForCustomer(null, null, creatorTeacher.getUid())).hasSize(1);

        when(userRepository.findById(otherTeacher.getUid())).thenReturn(Optional.of(otherTeacher));
        assertThat(quizService.getAllQuizzesForCustomer(null, null, otherTeacher.getUid())).isEmpty();

        // Student: no assigned classes -> hidden
        when(userRepository.findById(enrolledStudent.getUid())).thenReturn(Optional.of(enrolledStudent));
        when(classLocalContentRepository.findClassIdsByEntityIdAndEntityType(classOnlyCtx.getContextId(), EntityType.CONTEXT))
                .thenReturn(List.of());
        assertThat(quizService.getAllQuizzesForCustomer(null, null, enrolledStudent.getUid())).isEmpty();

        // Student: enrolled in assigned class -> visible
        when(classLocalContentRepository.findClassIdsByEntityIdAndEntityType(classOnlyCtx.getContextId(), EntityType.CONTEXT))
                .thenReturn(List.of(classId));
        when(classStudentRepository.findActiveClassroomsByStudentUid(enrolledStudent.getUid()))
                .thenReturn(List.of(Classroom.builder().id(classId).build()));
        assertThat(quizService.getAllQuizzesForCustomer(null, null, enrolledStudent.getUid())).hasSize(1);

        // Student: not enrolled in assigned class -> hidden
        when(userRepository.findById(unenrolledStudent.getUid())).thenReturn(Optional.of(unenrolledStudent));
        when(classStudentRepository.findActiveClassroomsByStudentUid(unenrolledStudent.getUid()))
                .thenReturn(List.of(Classroom.builder().id(UUID.randomUUID()).build()));
        assertThat(quizService.getAllQuizzesForCustomer(null, null, unenrolledStudent.getUid())).isEmpty();
    }

    // ==================== Customer: getQuizByIdForCustomer ====================

    @Test
    void getQuizByIdForCustomer_successWithUserAndAnonymous() {
        Quiz quiz = globalQuiz();
        UUID userId = UUID.randomUUID();
        User user = User.builder().uid(userId).role(UserRole.CUSTOMER).build();

        when(quizRepository.findActiveById(quiz.getQuizId())).thenReturn(Optional.of(quiz));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(quizSessionRepository.countCompletedByQuizAndUser(quiz.getQuizId(), userId)).thenReturn(2L);

        QuizCustomerResponse withUser = quizService.getQuizByIdForCustomer(quiz.getQuizId().toString(), userId);
        assertThat(withUser.getPlayCount()).isEqualTo(2);

        QuizCustomerResponse anon = quizService.getQuizByIdForCustomer(quiz.getQuizId().toString(), null);
        assertThat(anon.getPlayCount()).isEqualTo(0);
    }

    @Test
    void getQuizByIdForCustomer_invalidUuidOrNotFound_throws() {
        assertThatThrownBy(() -> quizService.getQuizByIdForCustomer("bad-uuid", null))
                .isInstanceOf(InvalidRequestException.class);

        UUID id = UUID.randomUUID();
        when(quizRepository.findActiveById(id)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> quizService.getQuizByIdForCustomer(id.toString(), null))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ==================== Customer: startQuiz & resumeQuiz & sanitize ====================

    @Test
    void startQuiz_sanitizesAllQuestionTypesAndHandlesMalformedJson() throws Exception {
        Quiz quiz = globalQuiz();
        quiz.setTimeLimitSeconds(900);
        UUID userId = UUID.randomUUID();
        User user = User.builder().uid(userId).role(UserRole.CUSTOMER).build();

        String mcJson = objectMapper.writeValueAsString(new MultipleChoiceQuestionData(
                List.of(new QuestionOption("A", "Opt A"), new QuestionOption("B", "Opt B")),
                List.of("A")));
        String matchingJson = objectMapper.writeValueAsString(new MatchingQuestionData(
                List.of(new MatchingItem("L1", "Left")),
                List.of(new MatchingItem("R1", "Right")),
                List.of(new MatchingPair("L1", "R1"))));
        String fibJson = objectMapper.writeValueAsString(new FillInBlankQuestionData(List.of("938"), false, true));

        Question qMc = Question.builder().questionId(UUID.randomUUID()).content("MC")
                .questionType(QuestionType.MULTIPLE_CHOICE).questionData(mcJson).build();
        Question qMcBad = Question.builder().questionId(UUID.randomUUID()).content("MC bad")
                .questionType(QuestionType.MULTIPLE_CHOICE).questionData("{bad").build();
        Question qMatch = Question.builder().questionId(UUID.randomUUID()).content("Match")
                .questionType(QuestionType.MATCHING).questionData(matchingJson).build();
        Question qMatchBad = Question.builder().questionId(UUID.randomUUID()).content("Match bad")
                .questionType(QuestionType.MATCHING).questionData("{bad").build();
        Question qFib = Question.builder().questionId(UUID.randomUUID()).content("FIB")
                .questionType(QuestionType.FILL_IN_BLANK).questionData(fibJson).build();
        Question qNull = Question.builder().questionId(UUID.randomUUID()).content("Null")
                .questionType(null).questionData(null).build();

        when(quizRepository.findActiveById(quiz.getQuizId())).thenReturn(Optional.of(quiz));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(quizSessionRepository.save(any(QuizSession.class))).thenAnswer(inv -> {
            QuizSession s = inv.getArgument(0);
            s.setSessionId(UUID.randomUUID());
            return s;
        });
        when(questionRepository.findActiveByQuizId(quiz.getQuizId()))
                .thenReturn(List.of(qMc, qMcBad, qMatch, qMatchBad, qFib, qNull));

        QuizStartResponse resp = quizService.startQuiz(quiz.getQuizId().toString(), userId, 300);

        assertThat(resp.getQuestions()).hasSize(6);
        // MC strips correctOptionIds, keeps options
        JsonNode mcOut = resp.getQuestions().get(0).getQuestionData();
        assertThat(mcOut.has("options")).isTrue();
        assertThat(mcOut.has("correctOptionIds")).isFalse();
        // Malformed MC -> null
        assertThat(resp.getQuestions().get(1).getQuestionData()).isNull();
        // Matching strips correctPairs
        JsonNode matchOut = resp.getQuestions().get(2).getQuestionData();
        assertThat(matchOut.has("leftItems")).isTrue();
        assertThat(matchOut.get("correctPairs").isNull()).isTrue();
        // Malformed Matching -> null
        assertThat(resp.getQuestions().get(3).getQuestionData()).isNull();
        // FillInBlank -> null
        assertThat(resp.getQuestions().get(4).getQuestionData()).isNull();
        // Null questionData -> null
        assertThat(resp.getQuestions().get(5).getQuestionData()).isNull();
    }

    @Test
    void startQuiz_notFoundQuizOrUser_throws() {
        UUID quizId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(quizRepository.findActiveById(quizId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> quizService.startQuiz(quizId.toString(), userId, null))
                .isInstanceOf(ResourceNotFoundException.class);

        Quiz quiz = globalQuiz();
        when(quizRepository.findActiveById(quiz.getQuizId())).thenReturn(Optional.of(quiz));
        when(userRepository.findById(userId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> quizService.startQuiz(quiz.getQuizId().toString(), userId, null))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void resumeQuiz_successAndErrors() {
        UUID userId = UUID.randomUUID();
        UUID otherUserId = UUID.randomUUID();
        User user = User.builder().uid(userId).build();
        Quiz quiz = globalQuiz();
        UUID sessionId = UUID.randomUUID();
        QuizSession session = QuizSession.builder().sessionId(sessionId).quiz(quiz).user(user).build();

        when(quizSessionRepository.findBySessionId(sessionId)).thenReturn(Optional.of(session));
        when(questionRepository.findActiveByQuizId(quiz.getQuizId())).thenReturn(List.of());

        QuizStartResponse resumed = quizService.resumeQuiz(sessionId, userId);
        assertThat(resumed.getSessionId()).isEqualTo(sessionId.toString());
        assertThat(resumed.getTitle()).isEqualTo(quiz.getTitle());

        assertThatThrownBy(() -> quizService.resumeQuiz(sessionId, otherUserId))
                .isInstanceOf(InvalidRequestException.class);

        UUID missingId = UUID.randomUUID();
        when(quizSessionRepository.findBySessionId(missingId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> quizService.resumeQuiz(missingId, userId))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ==================== Customer: submitQuiz ====================

    @Test
    void submitQuiz_validationErrors_ownershipAlreadySubmittedAndTimeExpired() {
        UUID userId = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        User owner = User.builder().uid(userId).build();
        Quiz quiz = globalQuiz();
        UUID sessionId = UUID.randomUUID();

        // Not found
        when(quizSessionRepository.findBySessionId(sessionId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> quizService.submitQuiz(
                QuizSubmitRequest.builder().sessionId(sessionId.toString()).answers(List.of()).build(), userId))
                .isInstanceOf(ResourceNotFoundException.class);

        // Wrong user
        QuizSession session = QuizSession.builder().sessionId(sessionId).quiz(quiz).user(owner)
                .startTime(LocalDateTime.now(ZoneOffset.UTC)).build();
        when(quizSessionRepository.findBySessionId(sessionId)).thenReturn(Optional.of(session));
        assertThatThrownBy(() -> quizService.submitQuiz(
                QuizSubmitRequest.builder().sessionId(sessionId.toString()).answers(List.of()).build(), otherId))
                .isInstanceOf(InvalidRequestException.class);

        // Already submitted
        session.setEndTime(LocalDateTime.now(ZoneOffset.UTC));
        assertThatThrownBy(() -> quizService.submitQuiz(
                QuizSubmitRequest.builder().sessionId(sessionId.toString()).answers(List.of()).build(), userId))
                .isInstanceOf(InvalidRequestException.class);

        // Time limit expired (> limitedTime + 60s)
        session.setEndTime(null);
        session.setLimitedTime(60);
        session.setStartTime(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(150));
        assertThatThrownBy(() -> quizService.submitQuiz(
                QuizSubmitRequest.builder().sessionId(sessionId.toString()).answers(List.of()).build(), userId))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("hết thời gian");
    }

    @Test
    void submitQuiz_gradesMultipleChoiceFillInBlankMatchingAndUnanswered() throws Exception {
        UUID userId = UUID.randomUUID();
        User owner = User.builder().uid(userId).build();
        Quiz quiz = globalQuiz();
        UUID sessionId = UUID.randomUUID();
        QuizSession session = QuizSession.builder()
                .sessionId(sessionId).quiz(quiz).user(owner)
                .startTime(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(80))
                .limitedTime(60) // within 59s grace window
                .answerDetails(new ArrayList<>())
                .build();

        Question qMcCorrect = Question.builder().questionId(UUID.randomUUID())
                .questionType(QuestionType.MULTIPLE_CHOICE)
                .questionData(objectMapper.writeValueAsString(new MultipleChoiceQuestionData(
                        List.of(new QuestionOption("A", "1"), new QuestionOption("B", "2")), List.of("A"))))
                .build();
        Question qMcBadJson = Question.builder().questionId(UUID.randomUUID())
                .questionType(QuestionType.MULTIPLE_CHOICE)
                .questionData("{bad")
                .build();
        Question qFibCaseSensitive = Question.builder().questionId(UUID.randomUUID())
                .questionType(QuestionType.FILL_IN_BLANK)
                .questionData(objectMapper.writeValueAsString(new FillInBlankQuestionData(List.of("Ngô Quyền"), true, false)))
                .build();
        Question qMatchSizeMismatch = Question.builder().questionId(UUID.randomUUID())
                .questionType(QuestionType.MATCHING)
                .questionData(objectMapper.writeValueAsString(new MatchingQuestionData(
                        List.of(new MatchingItem("L1", "A"), new MatchingItem("L2", "B")),
                        List.of(new MatchingItem("R1", "1"), new MatchingItem("R2", "2")),
                        List.of(new MatchingPair("L1", "R1"), new MatchingPair("L2", "R2")))))
                .build();
        Question qUnanswered = Question.builder().questionId(UUID.randomUUID())
                .questionType(QuestionType.MULTIPLE_CHOICE).build();

        when(quizSessionRepository.findBySessionId(sessionId)).thenReturn(Optional.of(session));
        when(questionRepository.findActiveByQuizId(quiz.getQuizId()))
                .thenReturn(List.of(qMcCorrect, qMcBadJson, qFibCaseSensitive, qMatchSizeMismatch, qUnanswered));
        when(quizSessionRepository.save(any())).thenReturn(session);

        List<AnswerDetailRequest> answers = List.of(
                AnswerDetailRequest.builder().questionId(qMcCorrect.getQuestionId().toString())
                        .answerData(objectMapper.valueToTree(new MultipleChoiceAnswerData(List.of("A")))).build(),
                AnswerDetailRequest.builder().questionId(qMcBadJson.getQuestionId().toString())
                        .answerData(objectMapper.valueToTree(new MultipleChoiceAnswerData(List.of("A")))).build(),
                AnswerDetailRequest.builder().questionId(qFibCaseSensitive.getQuestionId().toString())
                        .answerData(objectMapper.valueToTree(new FillInBlankAnswerData(List.of("Ngô Quyền")))).build(),
                AnswerDetailRequest.builder().questionId(qMatchSizeMismatch.getQuestionId().toString())
                        .answerData(objectMapper.valueToTree(new MatchingAnswerData(List.of(new MatchingPair("L1", "R1"))))).build()
        );

        QuizSubmitResponse resp = quizService.submitQuiz(
                QuizSubmitRequest.builder().sessionId(sessionId.toString()).answers(answers).build(), userId);

        assertThat(resp.getScore()).isEqualTo(2);
        assertThat(resp.getTotalQuestions()).isEqualTo(5);
        assertThat(resp.getPercentage()).isEqualTo(40.0);
        assertThat(resp.getCorrectAnswers()).containsExactly(0, 2);
        assertThat(resp.getWrongAnswers()).containsExactly(1, 3, 4);
        verify(gamificationService).recordProgress(userId.toString(), QuestType.QUIZ);
    }

    // ==================== History & Session Detail ====================

    @Test
    void getQuizHistory_emptyAndPopulatedAndByQuizId() {
        UUID userId = UUID.randomUUID();
        UUID quizId = UUID.randomUUID();
        Pageable pageable = PageRequest.of(0, 10);

        // Empty page via quizId == null
        when(quizSessionRepository.findCompletedByUserUid(userId, pageable)).thenReturn(Page.empty(pageable));
        PaginatedResponse<QuizHistoryResponse> empty = quizService.getQuizHistory(userId, null, pageable);
        assertThat(empty.getContent()).isEmpty();

        // Non-empty page via quizId != null
        Quiz quiz = Quiz.builder().quizId(quizId).title("Lịch sử").build();
        QuizSession s1 = QuizSession.builder().sessionId(UUID.randomUUID()).quiz(quiz)
                .score(4.0f).endTime(LocalDateTime.now(ZoneOffset.UTC)).build();
        QuizSession s2 = QuizSession.builder().sessionId(UUID.randomUUID()).quiz(null)
                .score(null).endTime(null).build();

        when(quizSessionRepository.findCompletedByUserUidAndQuizId(userId, quizId, pageable))
                .thenReturn(new PageImpl<>(List.of(s1, s2), pageable, 2));
        when(questionRepository.countActiveByQuizIds(List.of(quizId)))
                .thenReturn(List.<Object[]>of(new Object[]{quizId, 5}));

        PaginatedResponse<QuizHistoryResponse> res = quizService.getQuizHistory(userId, quizId, pageable);
        assertThat(res.getContent()).hasSize(2);
        assertThat(res.getContent().get(0).getPercentage()).isEqualTo(80.0);
        assertThat(res.getContent().get(1).getTotalQuestions()).isEqualTo(0);
    }

    @Test
    void getAllUsersQuizHistory_andGetQuizHistoryByUserId() {
        Pageable pageable = PageRequest.of(0, 10);
        UUID userId = UUID.randomUUID();
        when(quizSessionRepository.findAllCompleted(pageable)).thenReturn(Page.empty(pageable));
        assertThat(quizService.getAllUsersQuizHistory(pageable).getContent()).isEmpty();

        when(userRepository.findById(userId)).thenReturn(Optional.of(User.builder().uid(userId).build()));
        when(quizSessionRepository.findCompletedByUserUidForAdmin(userId, pageable)).thenReturn(Page.empty(pageable));
        assertThat(quizService.getQuizHistoryByUserId(userId.toString(), pageable).getContent()).isEmpty();

        UUID missingId = UUID.randomUUID();
        when(userRepository.findById(missingId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> quizService.getQuizHistoryByUserId(missingId.toString(), pageable))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void getSessionDetail_successForOwnerAndAdmin_andValidationErrors() {
        UUID userId = UUID.randomUUID();
        User owner = User.builder().uid(userId).build();
        Quiz quiz = globalQuiz();
        UUID sessionId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        QuizSession session = QuizSession.builder()
                .sessionId(sessionId).quiz(quiz).user(owner)
                .score(1.0f).limitedTime(300)
                .startTime(now.minusMinutes(2)).endTime(now).build();

        Question q1 = Question.builder().questionId(UUID.randomUUID()).content("Q1")
                .questionType(QuestionType.MULTIPLE_CHOICE).questionData("{\"options\":[]}").explanation("Exp").build();
        Question q2 = Question.builder().questionId(UUID.randomUUID()).content("Q2")
                .questionType(null).questionData("{bad-json").build();
        QuizAnswerDetail d1 = QuizAnswerDetail.builder()
                .question(q1).quizSession(session).answerData("{\"selectedOptionIds\":[\"A\"]}").isCorrect(true).build();

        when(quizSessionRepository.findBySessionId(sessionId)).thenReturn(Optional.of(session));
        when(quizAnswerDetailRepository.findBySessionId(sessionId)).thenReturn(List.of(d1));
        when(questionRepository.findActiveByQuizId(quiz.getQuizId())).thenReturn(List.of(q1, q2));

        // Owner access
        QuizSessionDetailResponse detail = quizService.getSessionDetail(sessionId.toString(), userId);
        assertThat(detail.getScore()).isEqualTo(1);
        assertThat(detail.getTotalQuestions()).isEqualTo(2);
        assertThat(detail.getPercentage()).isEqualTo(50.0);
        assertThat(detail.getQuestions().get(0).isCorrect()).isTrue();
        assertThat(detail.getQuestions().get(1).isCorrect()).isFalse();

        // Admin access (userId == null)
        QuizSessionDetailResponse adminDetail = quizService.getSessionDetail(sessionId.toString(), null);
        assertThat(adminDetail.getSessionId()).isEqualTo(sessionId.toString());

        // Wrong user
        assertThatThrownBy(() -> quizService.getSessionDetail(sessionId.toString(), UUID.randomUUID()))
                .isInstanceOf(InvalidRequestException.class);

        // Incomplete session
        session.setEndTime(null);
        assertThatThrownBy(() -> quizService.getSessionDetail(sessionId.toString(), userId))
                .isInstanceOf(InvalidRequestException.class);
    }

    // ==================== Staff: getAllQuizzesForStaff, createQuiz, updateQuiz, delete ====================

    @Test
    void getAllQuizzesForStaff_validEraInvalidEraEmptyPageAndSchoolScope() {
        Pageable pageable = PageRequest.of(0, 10);

        // Invalid era
        assertThatThrownBy(() -> quizService.getAllQuizzesForStaff(null, "INVALID_ERA", pageable, "ADMIN"))
                .isInstanceOf(InvalidRequestException.class);

        // Empty page with valid era
        when(quizRepository.findAllForStaff(isNull(), eq(EventEra.MEDIEVAL), eq(false), isNull(), eq(pageable)))
                .thenReturn(Page.empty(pageable));
        assertThat(quizService.getAllQuizzesForStaff(null, "medieval", pageable, "ADMIN").getContent()).isEmpty();

        // Teacher without school -> AccessDeniedException
        UUID teacherId = UUID.randomUUID();
        setAuthPrincipal(teacherId, "TEACHER");
        when(userRepository.findById(teacherId)).thenReturn(Optional.of(User.builder().uid(teacherId).school(null).build()));
        assertThatThrownBy(() -> quizService.getAllQuizzesForStaff(null, null, pageable, "TEACHER"))
                .isInstanceOf(AccessDeniedException.class);

        // Populated page with draft & inactive statuses + play counts + questions
        SecurityContextHolder.clearContext();
        Quiz draftQuiz = globalQuiz();
        draftQuiz.setIsPublished(false);
        Quiz deletedQuiz = globalQuiz();
        deletedQuiz.setDeletedAt(LocalDateTime.now(ZoneOffset.UTC));
        Question q = Question.builder().questionId(UUID.randomUUID()).content("Q").build();

        when(quizRepository.findAllForStaff(isNull(), isNull(), eq(false), isNull(), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(draftQuiz, deletedQuiz), pageable, 2));
        when(quizSessionRepository.countCompletedByQuizIds(anyList()))
                .thenReturn(List.<Object[]>of(new Object[]{draftQuiz.getQuizId(), 5L}));
        when(questionRepository.findActiveByQuizIds(anyList()))
                .thenReturn(List.<Object[]>of(new Object[]{draftQuiz.getQuizId(), q}));

        PaginatedResponse<QuizStaffResponse> staffPage = quizService.getAllQuizzesForStaff(null, null, pageable, "CONTENT_ADMIN");
        assertThat(staffPage.getContent()).hasSize(2);
        assertThat(staffPage.getContent().get(0).getStatus()).isEqualTo(ContentStatus.DRAFT);
        assertThat(staffPage.getContent().get(0).getPlayCount()).isEqualTo(5);
        assertThat(staffPage.getContent().get(1).getStatus()).isEqualTo(ContentStatus.INACTIVE);
    }

    @Test
    void createQuiz_validationAndTenantIsolationErrors() {
        UUID userId = UUID.randomUUID();
        UUID schoolAId = UUID.randomUUID();
        UUID schoolBId = UUID.randomUUID();
        School schoolA = School.builder().id(schoolAId).build();
        School schoolB = School.builder().id(schoolBId).build();
        User teacherA = User.builder().uid(userId).school(schoolA).build();
        HistoricalContext globalCtx = HistoricalContext.builder().contextId(UUID.randomUUID()).name("Global").build();
        HistoricalContext schoolBCtx = HistoricalContext.builder().contextId(UUID.randomUUID()).name("B").school(schoolB).build();
        HistoricalContext schoolACtx = HistoricalContext.builder().contextId(UUID.randomUUID()).name("A").school(schoolA).build();

        // Missing user
        when(userRepository.findById(userId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> quizService.createQuiz(
                CreateQuizRequest.builder().title("T").contextId(globalCtx.getContextId().toString()).build(), userId))
                .isInstanceOf(ResourceNotFoundException.class);

        // Teacher trying to create in global context
        setAuthPrincipal(userId, "TEACHER");
        when(userRepository.findById(userId)).thenReturn(Optional.of(teacherA));
        when(historicalContextRepository.findById(globalCtx.getContextId())).thenReturn(Optional.of(globalCtx));
        assertThatThrownBy(() -> quizService.createQuiz(
                CreateQuizRequest.builder().title("T").contextId(globalCtx.getContextId().toString()).build(), userId))
                .isInstanceOf(AccessDeniedException.class);

        // Teacher trying to create in other school context
        when(historicalContextRepository.findById(schoolBCtx.getContextId())).thenReturn(Optional.of(schoolBCtx));
        assertThatThrownBy(() -> quizService.createQuiz(
                CreateQuizRequest.builder().title("T").contextId(schoolBCtx.getContextId().toString()).build(), userId))
                .isInstanceOf(AccessDeniedException.class);

        // Duplicate title
        when(historicalContextRepository.findById(schoolACtx.getContextId())).thenReturn(Optional.of(schoolACtx));
        when(quizRepository.existsActiveByTitleInScope("Dup", schoolAId)).thenReturn(true);
        assertThatThrownBy(() -> quizService.createQuiz(
                CreateQuizRequest.builder().title("Dup").contextId(schoolACtx.getContextId().toString()).build(), userId))
                .isInstanceOf(DataConflictException.class);

        // Invalid timeLimitSeconds (< 60 and > 10800)
        when(quizRepository.existsActiveByTitleInScope("Valid", schoolAId)).thenReturn(false);
        assertThatThrownBy(() -> quizService.createQuiz(
                CreateQuizRequest.builder().title("Valid").contextId(schoolACtx.getContextId().toString())
                        .timeLimitSeconds(30).build(), userId))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> quizService.createQuiz(
                CreateQuizRequest.builder().title("Valid").contextId(schoolACtx.getContextId().toString())
                        .timeLimitSeconds(20000).build(), userId))
                .isInstanceOf(InvalidRequestException.class);

        // Missing difficulty on question
        when(quizRepository.save(any(Quiz.class))).thenAnswer(inv -> {
            Quiz q = inv.getArgument(0);
            q.setQuizId(UUID.randomUUID());
            return q;
        });
        assertThatThrownBy(() -> quizService.createQuiz(
                CreateQuizRequest.builder().title("Valid").contextId(schoolACtx.getContextId().toString())
                        .timeLimitSeconds(600)
                        .questions(List.of(QuestionRequest.builder().content("No diff").build()))
                        .build(), userId))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void updateQuiz_fullUpdateAndMoveContextGuardsAndTimeLimitClear() {
        Quiz quiz = globalQuiz();
        HistoricalContext anotherGlobalCtx = HistoricalContext.builder()
                .contextId(UUID.randomUUID()).name("New Global").era(EventEra.MODERN).build();
        HistoricalContext schoolCtx = HistoricalContext.builder()
                .contextId(UUID.randomUUID()).name("School").school(School.builder().id(UUID.randomUUID()).build()).build();

        when(quizRepository.findById(quiz.getQuizId())).thenReturn(Optional.of(quiz));
        when(historicalContextRepository.findById(anotherGlobalCtx.getContextId())).thenReturn(Optional.of(anotherGlobalCtx));
        when(historicalContextRepository.findById(schoolCtx.getContextId())).thenReturn(Optional.of(schoolCtx));
        when(quizRepository.existsActiveByTitleInScopeAndQuizIdNot("Updated Title", null, quiz.getQuizId())).thenReturn(false);
        when(quizRepository.save(any(Quiz.class))).thenAnswer(inv -> inv.getArgument(0));
        when(questionRepository.findActiveByQuizId(quiz.getQuizId())).thenReturn(List.of());

        // Move global quiz to school context -> InvalidRequestException
        assertThatThrownBy(() -> quizService.updateQuiz(quiz.getQuizId().toString(),
                UpdateQuizRequest.builder().contextId(schoolCtx.getContextId().toString()).build()))
                .isInstanceOf(InvalidRequestException.class);

        // Duplicate title -> DataConflictException
        when(quizRepository.existsActiveByTitleInScopeAndQuizIdNot("Taken", null, quiz.getQuizId())).thenReturn(true);
        assertThatThrownBy(() -> quizService.updateQuiz(quiz.getQuizId().toString(),
                UpdateQuizRequest.builder().title("Taken").build()))
                .isInstanceOf(DataConflictException.class);

        // Valid update with timeLimitSeconds = 300
        QuizStaffResponse updated = quizService.updateQuiz(quiz.getQuizId().toString(),
                UpdateQuizRequest.builder()
                        .title("Updated Title")
                        .contextId(anotherGlobalCtx.getContextId().toString())
                        .isPublished(false)
                        .timeLimitSeconds(300)
                        .build());
        assertThat(updated.getTitle()).isEqualTo("Updated Title");
        assertThat(updated.getTimeLimitSeconds()).isEqualTo(300);

        // Clear time limit with 0
        QuizStaffResponse cleared = quizService.updateQuiz(quiz.getQuizId().toString(),
                UpdateQuizRequest.builder().timeLimitSeconds(0).build());
        assertThat(cleared.getTimeLimitSeconds()).isNull();

        // Local quiz moved to global context -> AccessDeniedException
        Quiz localQuiz = Quiz.builder().quizId(UUID.randomUUID()).title("Local").historicalContext(schoolCtx).build();
        when(quizRepository.findById(localQuiz.getQuizId())).thenReturn(Optional.of(localQuiz));
        assertThatThrownBy(() -> quizService.updateQuiz(localQuiz.getQuizId().toString(),
                UpdateQuizRequest.builder().contextId(anotherGlobalCtx.getContextId().toString()).build()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void deleteQuizAndSoftDeleteQuiz_invokeCascadeHelper() {
        Quiz quiz = globalQuiz();
        when(quizRepository.findById(quiz.getQuizId())).thenReturn(Optional.of(quiz));

        quizService.deleteQuiz(quiz.getQuizId().toString());
        verify(cascadeSoftDeleteHelper).softDeleteAssignmentsByTypeAndTarget(eq(AssignmentType.QUIZ_TEST), eq(quiz.getQuizId()), any());
        verify(quizRepository).delete(quiz);

        quizService.softDeleteQuiz(quiz.getQuizId().toString());
        verify(cascadeSoftDeleteHelper).softDeleteQuizSessions(eq(quiz.getQuizId()), any());
        verify(quizRepository).save(quiz);
        assertThat(quiz.getDeletedAt()).isNotNull();
    }

    // ==================== Question Bank & Attach/Unlink ====================

    @Test
    void questionBank_getCreateUpdateSoftDeleteAttachUnlink() {
        Pageable pageable = PageRequest.of(0, 10);

        // Invalid questionType & difficulty
        assertThatThrownBy(() -> quizService.getQuestionBank("BAD_TYPE", null, null, pageable))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> quizService.getQuestionBank(null, "BAD_DIFF", null, pageable))
                .isInstanceOf(InvalidRequestException.class);

        // Empty bank page
        when(questionRepository.findAllForBank(eq(QuestionType.MULTIPLE_CHOICE), eq(QuestionDifficulty.EASY), isNull(), eq(pageable)))
                .thenReturn(Page.empty(pageable));
        assertThat(quizService.getQuestionBank("multiple_choice", "easy", " ", pageable).getContent()).isEmpty();

        // Populated bank page
        Question q = Question.builder().questionId(UUID.randomUUID()).content("Bank Q")
                .questionType(QuestionType.FILL_IN_BLANK).difficulty(QuestionDifficulty.MEDIUM).build();
        when(questionRepository.findAllForBank(isNull(), isNull(), isNull(), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(q), pageable, 1));
        when(quizQuestionRepository.findActivelyLinkedQuestionIds(List.of(q.getQuestionId())))
                .thenReturn(Set.of(q.getQuestionId()));

        PaginatedResponse<QuestionBankResponse> bank = quizService.getQuestionBank(null, null, null, pageable);
        assertThat(bank.getContent()).hasSize(1);
        assertThat(bank.getContent().get(0).isAssignedToQuiz()).isTrue();

        // createBankQuestion
        when(questionRepository.save(any(Question.class))).thenAnswer(inv -> {
            Question saved = inv.getArgument(0);
            if (saved.getQuestionId() == null) saved.setQuestionId(UUID.randomUUID());
            return saved;
        });
        QuestionBankResponse created = quizService.createBankQuestion(QuestionRequest.builder()
                .content("New").difficulty(QuestionDifficulty.HARD).questionType(QuestionType.FILL_IN_BLANK).build());
        assertThat(created.getContent()).isEqualTo("New");

        // updateBankQuestion happy path + deleted error
        when(questionRepository.findById(q.getQuestionId())).thenReturn(Optional.of(q));
        when(quizQuestionRepository.findActivelyLinkedQuestionIds(List.of(q.getQuestionId()))).thenReturn(Set.of());
        QuestionBankResponse updated = quizService.updateBankQuestion(q.getQuestionId().toString(),
                QuestionRequest.builder().content("Edited").explanation("Exp")
                        .difficulty(QuestionDifficulty.HARD).questionType(QuestionType.FILL_IN_BLANK)
                        .questionData(objectMapper.createObjectNode()).build());
        assertThat(updated.getContent()).isEqualTo("Edited");

        q.setDeletedAt(LocalDateTime.now(ZoneOffset.UTC));
        assertThatThrownBy(() -> quizService.updateBankQuestion(q.getQuestionId().toString(),
                QuestionRequest.builder().content("X").build()))
                .isInstanceOf(ResourceNotFoundException.class);

        // softDeleteBankQuestion
        q.setDeletedAt(null);
        quizService.softDeleteBankQuestion(q.getQuestionId().toString());
        assertThat(q.getDeletedAt()).isNotNull();

        // attachQuestionToQuiz: deleted, other school, conflict, DataIntegrityViolationException, success
        Quiz quiz = globalQuiz();
        when(quizRepository.findById(quiz.getQuizId())).thenReturn(Optional.of(quiz));

        // deleted question
        assertThatThrownBy(() -> quizService.attachQuestionToQuiz(quiz.getQuizId().toString(), q.getQuestionId().toString()))
                .isInstanceOf(InvalidRequestException.class);

        // other school question
        q.setDeletedAt(null);
        q.setSchool(School.builder().id(UUID.randomUUID()).build());
        assertThatThrownBy(() -> quizService.attachQuestionToQuiz(quiz.getQuizId().toString(), q.getQuestionId().toString()))
                .isInstanceOf(InvalidRequestException.class);

        // already linked
        q.setSchool(null);
        when(quizQuestionRepository.existsByQuiz_QuizIdAndQuestion_QuestionId(quiz.getQuizId(), q.getQuestionId())).thenReturn(true);
        assertThatThrownBy(() -> quizService.attachQuestionToQuiz(quiz.getQuizId().toString(), q.getQuestionId().toString()))
                .isInstanceOf(DataConflictException.class);

        // DataIntegrityViolationException on save
        when(quizQuestionRepository.existsByQuiz_QuizIdAndQuestion_QuestionId(quiz.getQuizId(), q.getQuestionId())).thenReturn(false);
        when(quizQuestionRepository.findMaxOrderIndex(quiz.getQuizId())).thenReturn(1);
        when(quizQuestionRepository.save(any(QuizQuestion.class))).thenThrow(new DataIntegrityViolationException("dup"));
        assertThatThrownBy(() -> quizService.attachQuestionToQuiz(quiz.getQuizId().toString(), q.getQuestionId().toString()))
                .isInstanceOf(DataConflictException.class);

        // unlinkQuestionFromQuiz not linked -> ResourceNotFoundException
        when(quizQuestionRepository.findById(new QuizQuestionId(quiz.getQuizId(), q.getQuestionId()))).thenReturn(Optional.empty());
        assertThatThrownBy(() -> quizService.unlinkQuestionFromQuiz(quiz.getQuizId().toString(), q.getQuestionId().toString()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ==================== Helpers ====================

    private Quiz globalQuiz() {
        User creator = User.builder().uid(UUID.randomUUID()).userName("admin").build();
        HistoricalContext ctx = HistoricalContext.builder()
                .contextId(UUID.randomUUID()).name("Global Context").era(EventEra.ANCIENT).createdBy(creator).build();
        return Quiz.builder()
                .quizId(UUID.randomUUID())
                .title("Global Quiz")
                .historicalContext(ctx)
                .createdBy(creator)
                .isPublished(true)
                .build();
    }

    private void setAuthPrincipal(UUID uid, String role) {
        AuthenticatedPrincipal principal = new AuthenticatedPrincipal("staff@school.edu", uid.toString(), role);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }
}
