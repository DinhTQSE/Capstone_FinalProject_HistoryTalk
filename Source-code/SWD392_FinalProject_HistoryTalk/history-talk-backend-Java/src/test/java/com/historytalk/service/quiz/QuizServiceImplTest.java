package com.historytalk.service.quiz;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.quiz.CreateQuizRequest;
import com.historytalk.dto.quiz.QuestionRequest;
import com.historytalk.dto.quiz.QuestionResponse;
import com.historytalk.dto.quiz.QuizStaffResponse;
import com.historytalk.dto.quiz.QuizStartResponse;
import com.historytalk.entity.enums.QuestionDifficulty;
import com.historytalk.entity.enums.QuestionType;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.quiz.Question;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.entity.quiz.QuizQuestion;
import com.historytalk.entity.quiz.QuizQuestionId;
import com.historytalk.entity.quiz.QuizSession;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.QuestionRepository;
import com.historytalk.repository.QuizQuestionRepository;
import com.historytalk.repository.QuizRepository;
import com.historytalk.repository.QuizSessionRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.security.AuthenticatedPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuizServiceImplTest {

    @Mock
    private QuizRepository quizRepository;

    @Mock
    private QuestionRepository questionRepository;

    @Mock
    private QuizSessionRepository quizSessionRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private HistoricalContextRepository historicalContextRepository;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private QuestionDataValidator questionDataValidator;

    @Mock
    private QuizQuestionRepository quizQuestionRepository;

    @InjectMocks
    private QuizServiceImpl quizService;

    @Test
    void getAllQuizzesForStaffExcludesDeletedRecords() {
        Pageable pageable = PageRequest.of(0, 10);
        Quiz quiz = activeQuiz();

        when(quizRepository.findAllForStaff(eq("history"), any(), eq(false), isNull(), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(quiz), pageable, 1));
        when(questionRepository.findActiveByQuizIds(List.of(quiz.getQuizId()))).thenReturn(List.of());

        PaginatedResponse<QuizStaffResponse> response =
                quizService.getAllQuizzesForStaff("history", null, pageable, "CONTENT_ADMIN");

        assertThat(response.getContent()).hasSize(1);
        ArgumentCaptor<Boolean> includeDeletedCaptor = ArgumentCaptor.forClass(Boolean.class);
        verify(quizRepository).findAllForStaff(eq("history"), any(), includeDeletedCaptor.capture(), isNull(), eq(pageable));
        assertThat(includeDeletedCaptor.getValue()).isFalse();
    }

    @Test
    void quizStaffResponseJsonDoesNotExposeDeletedAt() throws Exception {
        QuizStaffResponse response = QuizStaffResponse.builder()
                .quizId(UUID.randomUUID().toString())
                .title("Tran Dynasty Quiz")
                .build();

        String json = new ObjectMapper().writeValueAsString(response);

        assertThat(json).doesNotContain("deletedAt");
    }

    @Test
    void updateQuestionTypeOnlyRevalidatesExistingData() throws Exception {
        Quiz quiz = activeQuiz();
        Question question = Question.builder()
                .questionId(UUID.randomUUID())
                .content("Ai chỉ huy?")
                .questionType(QuestionType.MULTIPLE_CHOICE)
                .questionData("{\"options\":[],\"correctOptionIds\":[]}")
                .build();
        QuestionRequest request = QuestionRequest.builder()
                .questionType(QuestionType.MATCHING)
                .build();

        when(quizRepository.findById(quiz.getQuizId())).thenReturn(Optional.of(quiz));
        when(questionRepository.findById(question.getQuestionId())).thenReturn(Optional.of(question));
        when(quizQuestionRepository.existsByQuiz_QuizIdAndQuestion_QuestionId(quiz.getQuizId(), question.getQuestionId()))
                .thenReturn(true);
        when(objectMapper.readTree(question.getQuestionData())).thenReturn(new ObjectMapper().createObjectNode());
        doThrow(new InvalidRequestException("invalid")).when(questionDataValidator)
                .validate(eq(QuestionType.MATCHING), any());

        assertThatThrownBy(() -> quizService.updateQuestion(
                quiz.getQuizId().toString(), question.getQuestionId().toString(), request))
                .isInstanceOf(InvalidRequestException.class);

        verify(questionDataValidator).validate(eq(QuestionType.MATCHING), any());
        verify(questionRepository, never()).save(any());
    }

    @Test
    void updateBankQuestionTypeOnlyRevalidatesExistingData() throws Exception {
        Question question = Question.builder()
                .questionId(UUID.randomUUID())
                .content("Ai chỉ huy?")
                .questionType(QuestionType.MULTIPLE_CHOICE)
                .questionData("{\"options\":[],\"correctOptionIds\":[]}")
                .build();
        QuestionRequest request = QuestionRequest.builder()
                .questionType(QuestionType.FILL_IN_BLANK)
                .build();

        when(questionRepository.findById(question.getQuestionId())).thenReturn(Optional.of(question));
        when(objectMapper.readTree(question.getQuestionData())).thenReturn(new ObjectMapper().createObjectNode());
        doThrow(new InvalidRequestException("invalid")).when(questionDataValidator)
                .validate(eq(QuestionType.FILL_IN_BLANK), any());

        assertThatThrownBy(() -> quizService.updateBankQuestion(question.getQuestionId().toString(), request))
                .isInstanceOf(InvalidRequestException.class);

        verify(questionRepository, never()).save(any());
    }

    @Test
    void createQuiz_linksEachQuestionInOrder() {
        Quiz template = activeQuiz();
        UUID quizId = template.getQuizId();
        CreateQuizRequest request = CreateQuizRequest.builder()
                .title("Bạch Đằng")
                .contextId(template.getHistoricalContext().getContextId().toString())
                .questions(List.of(questionRequest("Câu 1"), questionRequest("Câu 2")))
                .build();

        when(quizRepository.existsActiveByTitleInScope(eq("Bạch Đằng"), isNull())).thenReturn(false);
        when(userRepository.findById(template.getCreatedBy().getUid())).thenReturn(Optional.of(template.getCreatedBy()));
        when(historicalContextRepository.findById(template.getHistoricalContext().getContextId()))
                .thenReturn(Optional.of(template.getHistoricalContext()));
        when(quizRepository.save(any(Quiz.class))).thenAnswer(inv -> {
            Quiz q = inv.getArgument(0);
            q.setQuizId(quizId);
            return q;
        });
        when(questionRepository.save(any(Question.class))).thenAnswer(inv -> {
            Question q = inv.getArgument(0);
            q.setQuestionId(UUID.randomUUID());
            return q;
        });

        quizService.createQuiz(request, template.getCreatedBy().getUid());

        ArgumentCaptor<QuizQuestion> links = ArgumentCaptor.forClass(QuizQuestion.class);
        verify(quizQuestionRepository, times(2)).save(links.capture());
        assertThat(links.getAllValues()).extracting(QuizQuestion::getOrderIndex).containsExactly(0, 1);
        assertThat(links.getAllValues()).allSatisfy(l -> assertThat(l.getQuiz().getQuizId()).isEqualTo(quizId));
        assertThat(links.getAllValues()).extracting(l -> l.getQuestion().getContent())
                .containsExactly("Câu 1", "Câu 2");
    }

    @Test
    void addQuestion_linksAfterCurrentMaxOrder() {
        Quiz quiz = activeQuiz();
        when(quizRepository.findById(quiz.getQuizId())).thenReturn(Optional.of(quiz));
        when(questionRepository.save(any(Question.class))).thenAnswer(inv -> {
            Question q = inv.getArgument(0);
            q.setQuestionId(UUID.randomUUID());
            return q;
        });
        when(quizQuestionRepository.findMaxOrderIndex(quiz.getQuizId())).thenReturn(4);

        quizService.addQuestion(quiz.getQuizId().toString(), questionRequest("Câu mới"));

        ArgumentCaptor<QuizQuestion> link = ArgumentCaptor.forClass(QuizQuestion.class);
        verify(quizQuestionRepository).save(link.capture());
        assertThat(link.getValue().getOrderIndex()).isEqualTo(5);
        assertThat(link.getValue().getQuiz()).isSameAs(quiz);
    }

    @Test
    void updateQuestion_notLinkedToQuiz_rejected() {
        Quiz quiz = activeQuiz();
        Question question = Question.builder().questionId(UUID.randomUUID()).content("Câu khác").build();
        when(quizRepository.findById(quiz.getQuizId())).thenReturn(Optional.of(quiz));
        when(questionRepository.findById(question.getQuestionId())).thenReturn(Optional.of(question));
        when(quizQuestionRepository.existsByQuiz_QuizIdAndQuestion_QuestionId(quiz.getQuizId(), question.getQuestionId()))
                .thenReturn(false);

        assertThatThrownBy(() -> quizService.updateQuestion(
                quiz.getQuizId().toString(), question.getQuestionId().toString(), questionRequest("Sửa")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Câu hỏi không thuộc về quiz");
        verify(questionRepository, never()).save(any());
    }

    @Test
    void updateQuestion_softDeletedQuestion_throwsNotFoundAndSavesNothing() {
        Quiz quiz = activeQuiz();
        Question question = Question.builder().questionId(UUID.randomUUID()).content("Câu đã xóa")
                .deletedAt(LocalDateTime.now()).build();
        when(quizRepository.findById(quiz.getQuizId())).thenReturn(Optional.of(quiz));
        when(questionRepository.findById(question.getQuestionId())).thenReturn(Optional.of(question));

        assertThatThrownBy(() -> quizService.updateQuestion(
                quiz.getQuizId().toString(), question.getQuestionId().toString(), questionRequest("Sửa")))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Không tìm thấy câu hỏi: " + question.getQuestionId());
        verify(questionRepository, never()).save(any());
    }

    @Test
    void deleteQuestion_unlinksWithoutDeletingQuestion() {
        Quiz quiz = activeQuiz();
        Question question = Question.builder().questionId(UUID.randomUUID()).build();
        QuizQuestion link = QuizQuestion.builder().quiz(quiz).question(question).orderIndex(0).build();
        when(quizRepository.findById(quiz.getQuizId())).thenReturn(Optional.of(quiz));
        when(questionRepository.findById(question.getQuestionId())).thenReturn(Optional.of(question));
        when(quizQuestionRepository.findById(new QuizQuestionId(quiz.getQuizId(), question.getQuestionId())))
                .thenReturn(Optional.of(link));

        quizService.deleteQuestion(quiz.getQuizId().toString(), question.getQuestionId().toString());

        verify(quizQuestionRepository).delete(link);
        verify(questionRepository, never()).delete(any());
    }

    @Test
    void deleteQuiz_keepsQuestionsInBank() {
        Quiz quiz = activeQuiz();
        quiz.setQuestions(new java.util.ArrayList<>(List.of(Question.builder().questionId(UUID.randomUUID()).build())));
        when(quizRepository.findById(quiz.getQuizId())).thenReturn(Optional.of(quiz));

        quizService.deleteQuiz(quiz.getQuizId().toString());

        verify(quizRepository).delete(quiz);
        verify(questionRepository, never()).delete(any());
        verify(questionRepository, never()).deleteAll(any());
    }

    @Test
    void updateQuestion_nullDifficultyKeepsExisting() {
        Quiz quiz = activeQuiz();
        Question question = Question.builder().questionId(UUID.randomUUID()).content("Cũ")
                .difficulty(QuestionDifficulty.HARD).build();
        when(quizRepository.findById(quiz.getQuizId())).thenReturn(Optional.of(quiz));
        when(questionRepository.findById(question.getQuestionId())).thenReturn(Optional.of(question));
        when(quizQuestionRepository.existsByQuiz_QuizIdAndQuestion_QuestionId(quiz.getQuizId(), question.getQuestionId()))
                .thenReturn(true);

        quizService.updateQuestion(quiz.getQuizId().toString(), question.getQuestionId().toString(),
                QuestionRequest.builder().content("Mới").questionType(null).build());

        ArgumentCaptor<Question> saved = ArgumentCaptor.forClass(Question.class);
        verify(questionRepository).save(saved.capture());
        assertThat(saved.getValue().getContent()).isEqualTo("Mới");
        assertThat(saved.getValue().getDifficulty()).isEqualTo(QuestionDifficulty.HARD);
    }

    @Test
    void quizStaffResponseJsonHasNoLevel() throws Exception {
        QuizStaffResponse response = QuizStaffResponse.builder()
                .quizId(UUID.randomUUID().toString())
                .title("Tran Dynasty Quiz")
                .build();

        String json = new ObjectMapper().writeValueAsString(response);

        assertThat(json).doesNotContain("\"level\"");
    }

    @Test
    void startQuiz_questionsCarryDifficulty() {
        Quiz quiz = activeQuiz();
        User learner = User.builder().uid(UUID.randomUUID()).userName("learner").build();
        when(quizRepository.findActiveById(quiz.getQuizId())).thenReturn(Optional.of(quiz));
        when(userRepository.findById(learner.getUid())).thenReturn(Optional.of(learner));
        when(quizSessionRepository.save(any(QuizSession.class))).thenAnswer(inv -> {
            QuizSession s = inv.getArgument(0);
            s.setSessionId(UUID.randomUUID());
            return s;
        });
        when(questionRepository.findActiveByQuizId(quiz.getQuizId())).thenReturn(List.of(
                questionWithDifficulty(QuestionDifficulty.EASY), questionWithDifficulty(QuestionDifficulty.HARD)));

        QuizStartResponse response = quizService.startQuiz(quiz.getQuizId().toString(), learner.getUid(), null);

        assertThat(response.getQuestions()).extracting(QuestionResponse::getDifficulty)
                .containsExactly(QuestionDifficulty.EASY, QuestionDifficulty.HARD);
    }

    @Test
    void staffQuizDetail_questionsCarryDifficulty() {
        Quiz quiz = activeQuiz();
        when(quizRepository.findById(quiz.getQuizId())).thenReturn(Optional.of(quiz));
        when(questionRepository.findActiveByQuizId(quiz.getQuizId())).thenReturn(List.of(
                questionWithDifficulty(QuestionDifficulty.MEDIUM), questionWithDifficulty(QuestionDifficulty.EASY)));

        QuizStaffResponse response = quizService.getQuizByIdForStaff(quiz.getQuizId().toString());

        assertThat(response.getQuestions()).extracting(QuestionResponse::getDifficulty)
                .containsExactly(QuestionDifficulty.MEDIUM, QuestionDifficulty.EASY);
    }

    private Question questionWithDifficulty(QuestionDifficulty difficulty) {
        return Question.builder()
                .questionId(UUID.randomUUID())
                .content("Câu " + difficulty)
                .questionType(QuestionType.FILL_IN_BLANK)
                .difficulty(difficulty)
                .build();
    }

    private QuestionRequest questionRequest(String content) {
        return QuestionRequest.builder()
                .content(content)
                .questionType(QuestionType.FILL_IN_BLANK)
                .difficulty(QuestionDifficulty.EASY)
                .build();
    }

    private Quiz activeQuiz() {
        User creator = User.builder()
                .uid(UUID.randomUUID())
                .userName("staff")
                .build();
        HistoricalContext context = HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .name("Tran Dynasty")
                .description("Historical context description")
                .createdBy(creator)
                .build();
        return Quiz.builder()
                .quizId(UUID.randomUUID())
                .title("Tran Dynasty Quiz")
                .historicalContext(context)
                .createdBy(creator)
                .isPublished(true)
                .build();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void customerCannotViewOrStartOtherSchoolLocalQuiz() {
        UUID schoolAId = UUID.randomUUID();
        UUID schoolBId = UUID.randomUUID();
        Quiz schoolAQuiz = localQuiz(schoolAId);

        User schoolBStudent = User.builder()
                .uid(UUID.randomUUID())
                .school(School.builder().id(schoolBId).build())
                .build();

        when(quizRepository.findActiveById(schoolAQuiz.getQuizId())).thenReturn(Optional.of(schoolAQuiz));
        when(userRepository.findById(schoolBStudent.getUid())).thenReturn(Optional.of(schoolBStudent));

        assertThatThrownBy(() -> quizService.getQuizByIdForCustomer(schoolAQuiz.getQuizId().toString(), schoolBStudent.getUid()))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThatThrownBy(() -> quizService.startQuiz(schoolAQuiz.getQuizId().toString(), schoolBStudent.getUid(), null))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void teacherCanViewGlobalQuizInStaffButCannotModifyOrDeleteIt() {
        UUID schoolAId = UUID.randomUUID();
        User teacherA = User.builder()
                .uid(UUID.randomUUID())
                .school(School.builder().id(schoolAId).build())
                .build();
        setAuthPrincipal(teacherA.getUid(), "TEACHER");

        Quiz globalQuiz = activeQuiz();
        when(quizRepository.findById(globalQuiz.getQuizId())).thenReturn(Optional.of(globalQuiz));
        when(userRepository.findById(teacherA.getUid())).thenReturn(Optional.of(teacherA));
        when(questionRepository.findActiveByQuizId(globalQuiz.getQuizId())).thenReturn(List.of());

        QuizStaffResponse viewed = quizService.getQuizByIdForStaff(globalQuiz.getQuizId().toString());
        assertThat(viewed.getQuizId()).isEqualTo(globalQuiz.getQuizId().toString());

        assertThatThrownBy(() -> quizService.softDeleteQuiz(globalQuiz.getQuizId().toString()))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> quizService.deleteQuiz(globalQuiz.getQuizId().toString()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void teacherCannotViewOrModifyOtherSchoolLocalQuiz() {
        UUID schoolAId = UUID.randomUUID();
        UUID schoolBId = UUID.randomUUID();
        User teacherA = User.builder()
                .uid(UUID.randomUUID())
                .school(School.builder().id(schoolAId).build())
                .build();
        setAuthPrincipal(teacherA.getUid(), "TEACHER");

        Quiz schoolBQuiz = localQuiz(schoolBId);
        when(quizRepository.findById(schoolBQuiz.getQuizId())).thenReturn(Optional.of(schoolBQuiz));
        when(userRepository.findById(teacherA.getUid())).thenReturn(Optional.of(teacherA));

        assertThatThrownBy(() -> quizService.getQuizByIdForStaff(schoolBQuiz.getQuizId().toString()))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> quizService.softDeleteQuiz(schoolBQuiz.getQuizId().toString()))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void getQuizByIdForStaffRejectsSoftDeletedQuiz() {
        Quiz deletedQuiz = activeQuiz();
        deletedQuiz.setDeletedAt(LocalDateTime.now());

        when(quizRepository.findById(deletedQuiz.getQuizId())).thenReturn(Optional.of(deletedQuiz));

        assertThatThrownBy(() -> quizService.getQuizByIdForStaff(deletedQuiz.getQuizId().toString()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void addQuestionToLocalQuizSetsSchoolIdForTenantIsolation() {
        UUID schoolId = UUID.randomUUID();
        Quiz schoolQuiz = localQuiz(schoolId);
        ObjectMapper realMapper = new ObjectMapper();
        QuestionRequest req = QuestionRequest.builder()
                .content("Câu hỏi lịch sử địa phương")
                .questionType(QuestionType.MULTIPLE_CHOICE)
                .difficulty(QuestionDifficulty.EASY)
                .questionData(realMapper.createObjectNode()
                        .put("correctIndex", 0)
                        .set("options", realMapper.createArrayNode().add("A").add("B")))
                .build();

        when(quizRepository.findById(schoolQuiz.getQuizId())).thenReturn(Optional.of(schoolQuiz));
        when(quizQuestionRepository.findMaxOrderIndex(schoolQuiz.getQuizId())).thenReturn(-1);
        when(questionRepository.save(any(Question.class))).thenAnswer(inv -> {
            Question q = inv.getArgument(0);
            q.setQuestionId(UUID.randomUUID());
            return q;
        });

        quizService.addQuestion(schoolQuiz.getQuizId().toString(), req);

        ArgumentCaptor<Question> savedCaptor = ArgumentCaptor.forClass(Question.class);
        verify(questionRepository).save(savedCaptor.capture());
        assertThat(savedCaptor.getValue().getSchool()).isNotNull();
        assertThat(savedCaptor.getValue().getSchool().getId()).isEqualTo(schoolId);
    }

    @Test
    void teacherCannotUpdateGlobalOrSharedQuestionFromLocalQuiz() {
        UUID schoolAId = UUID.randomUUID();
        User teacherA = User.builder()
                .uid(UUID.randomUUID())
                .school(School.builder().id(schoolAId).build())
                .build();
        setAuthPrincipal(teacherA.getUid(), "TEACHER");

        Quiz schoolAQuiz = localQuiz(schoolAId);
        Question globalQuestion = Question.builder()
                .questionId(UUID.randomUUID())
                .content("Câu hỏi Global")
                .questionType(QuestionType.MULTIPLE_CHOICE)
                .difficulty(QuestionDifficulty.MEDIUM)
                .school(null)
                .build();

        Question sharedSchoolQuestion = Question.builder()
                .questionId(UUID.randomUUID())
                .content("Câu hỏi bị dùng chung với quiz Global")
                .questionType(QuestionType.MULTIPLE_CHOICE)
                .difficulty(QuestionDifficulty.MEDIUM)
                .school(School.builder().id(schoolAId).build())
                .build();

        QuestionRequest updateReq = QuestionRequest.builder().content("Nội dung bị sửa đè").build();

        when(userRepository.findById(teacherA.getUid())).thenReturn(Optional.of(teacherA));
        when(quizRepository.findById(schoolAQuiz.getQuizId())).thenReturn(Optional.of(schoolAQuiz));
        when(questionRepository.findById(globalQuestion.getQuestionId())).thenReturn(Optional.of(globalQuestion));
        when(quizQuestionRepository.existsByQuiz_QuizIdAndQuestion_QuestionId(
                schoolAQuiz.getQuizId(), globalQuestion.getQuestionId())).thenReturn(true);

        // Case 1: question belongs to global bank (school == null)
        assertThatThrownBy(() -> quizService.updateQuestion(
                schoolAQuiz.getQuizId().toString(), globalQuestion.getQuestionId().toString(), updateReq))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("ngân hàng chung");

        // Case 2: question has school A but is also linked to a quiz outside school A (e.g. Global quiz)
        when(questionRepository.findById(sharedSchoolQuestion.getQuestionId())).thenReturn(Optional.of(sharedSchoolQuestion));
        when(quizQuestionRepository.existsByQuiz_QuizIdAndQuestion_QuestionId(
                schoolAQuiz.getQuizId(), sharedSchoolQuestion.getQuestionId())).thenReturn(true);
        when(quizQuestionRepository.existsLinkOutsideSchool(sharedSchoolQuestion.getQuestionId(), schoolAId))
                .thenReturn(true);

        assertThatThrownBy(() -> quizService.updateQuestion(
                schoolAQuiz.getQuizId().toString(), sharedSchoolQuestion.getQuestionId().toString(), updateReq))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("dùng chung");

        verify(questionRepository, never()).save(any());
    }

    @Test
    void contentAdminBankEndpointsRejectSchoolScopedQuestion() {
        UUID schoolId = UUID.randomUUID();
        Question localQuestion = Question.builder()
                .questionId(UUID.randomUUID())
                .content("Câu hỏi riêng của trường")
                .school(School.builder().id(schoolId).build())
                .build();
        when(questionRepository.findById(localQuestion.getQuestionId())).thenReturn(Optional.of(localQuestion));

        assertThatThrownBy(() -> quizService.updateBankQuestion(
                localQuestion.getQuestionId().toString(), QuestionRequest.builder().content("Sửa").build()))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> quizService.softDeleteBankQuestion(localQuestion.getQuestionId().toString()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private Quiz localQuiz(UUID schoolId) {
        School school = School.builder().id(schoolId).build();
        User creator = User.builder().uid(UUID.randomUUID()).userName("teacher").school(school).build();
        HistoricalContext context = HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .name("Local Context")
                .school(school)
                .createdBy(creator)
                .build();
        return Quiz.builder()
                .quizId(UUID.randomUUID())
                .title("Local School Quiz")
                .historicalContext(context)
                .createdBy(creator)
                .isPublished(true)
                .build();
    }

    private void setAuthPrincipal(UUID uid, String role) {
        AuthenticatedPrincipal principal = new AuthenticatedPrincipal("test@school.edu", uid.toString(), role);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }
}
