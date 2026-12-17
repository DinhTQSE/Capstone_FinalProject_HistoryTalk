package com.historytalk.service.quiz;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.quiz.*;
import com.historytalk.dto.quiz.quizdata.FillInBlankAnswerData;
import com.historytalk.dto.quiz.quizdata.FillInBlankQuestionData;
import com.historytalk.dto.quiz.quizdata.MatchingAnswerData;
import com.historytalk.dto.quiz.quizdata.MatchingPair;
import com.historytalk.dto.quiz.quizdata.MatchingQuestionData;
import com.historytalk.dto.quiz.quizdata.MultipleChoiceAnswerData;
import com.historytalk.dto.quiz.quizdata.MultipleChoiceQuestionData;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.ContentScope;
import com.historytalk.entity.enums.ContentStatus;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.EventEra;
import com.historytalk.entity.enums.QuestType;
import com.historytalk.entity.enums.QuestionType;
import com.historytalk.entity.enums.QuestionDifficulty;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.utils.SecurityUtils;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.QuestionRepository;
import com.historytalk.repository.QuizAnswerDetailRepository;
import com.historytalk.repository.QuizQuestionRepository;
import com.historytalk.repository.QuizRepository;
import com.historytalk.repository.QuizSessionRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.assignment.AssignmentRepository;
import com.historytalk.service.gamification.GamificationService;
import com.historytalk.service.quiz.csv.QuizCsvFileReader;
import com.historytalk.service.quiz.csv.QuizCsvRowParser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class QuizServiceImpl implements QuizService {

    /** Matches {@code quiz.title} column length. */
    private static final int QUIZ_TITLE_MAX_LENGTH = 255;

    private final QuizRepository quizRepository;
    private final QuestionRepository questionRepository;
    private final QuizSessionRepository quizSessionRepository;
    private final QuizAnswerDetailRepository quizAnswerDetailRepository;
    private final UserRepository userRepository;
    private final HistoricalContextRepository historicalContextRepository;
    private final ObjectMapper objectMapper;
    private final GamificationService gamificationService;
    private final QuizQuestionRepository quizQuestionRepository;
    private final QuestionDataValidator questionDataValidator;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AssignmentRepository assignmentRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.repository.ClassLocalContentRepository classLocalContentRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.repository.classroom.ClassStudentRepository classStudentRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.service.common.CascadeSoftDeleteHelper cascadeSoftDeleteHelper;
    private final QuizCsvFileReader quizCsvFileReader;
    private final QuizCsvRowParser quizCsvRowParser;

    // ==================== Customer ====================

    @Override
    @Transactional(readOnly = true)
    public List<QuizCustomerResponse> getAllQuizzesForCustomer(String search, String contextId, UUID userId) {
        log.info("getAllQuizzesForCustomer: search={}, contextId={}", search, contextId);
        UUID contextUuid = null;
        if (contextId != null && !contextId.isBlank()) {
            try {
                contextUuid = UUID.fromString(contextId);
            } catch (IllegalArgumentException e) {
                log.warn("Invalid contextId format: {}", contextId);
            }
        }
        User viewer = userId != null ? userRepository.findById(userId).orElse(null) : null;
        UUID schoolId = (viewer != null && viewer.getSchool() != null) ? viewer.getSchool().getId() : null;
        List<Quiz> quizzes = quizRepository.findAllActiveForCustomer(normalize(search), contextUuid, schoolId)
                .stream()
                .filter(q -> canLearnerViewQuizScope(q, viewer))
                .toList();
        if (quizzes.isEmpty()) {
            return List.of();
        }
        Map<UUID, Long> playCountMap = new java.util.HashMap<>();
        if (userId != null) {
            List<UUID> quizIds = quizzes.stream().map(Quiz::getQuizId).toList();
            for (Object[] row : quizSessionRepository.countCompletedByQuizIdsAndUser(quizIds, userId)) {
                playCountMap.put((UUID) row[0], ((Number) row[1]).longValue());
            }
        }
        return quizzes.stream()
                .map(q -> mapToCustomerResponse(q, playCountMap.getOrDefault(q.getQuizId(), 0L)))
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public QuizCustomerResponse getQuizByIdForCustomer(String quizId, UUID userId) {
        log.info("getQuizByIdForCustomer: quizId={}", quizId);
        UUID uuid = parseUuid(quizId, "quizId");
        Quiz quiz = quizRepository.findActiveById(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy quiz: " + quizId));
        User viewer = userId != null ? userRepository.findById(userId).orElse(null) : null;
        UUID userSchoolId = (viewer != null && viewer.getSchool() != null) ? viewer.getSchool().getId() : null;
        assertCanReadQuizForCustomer(quiz, userSchoolId, viewer, quizId);
        long playCount = userId != null
                ? quizSessionRepository.countCompletedByQuizAndUser(uuid, userId)
                : 0L;
        return mapToCustomerResponse(quiz, playCount);
    }

    @Override
    @Transactional
    public QuizStartResponse startQuiz(String quizId, UUID userId, Integer limitedTime) {
        log.info("startQuiz: quizId={}, userId={}, limitedTime={}", quizId, userId, limitedTime);
        UUID uuid = parseUuid(quizId, "quizId");
        Quiz quiz = quizRepository.findActiveById(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy quiz: " + quizId));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng: " + userId));
        UUID userSchoolId = user.getSchool() != null ? user.getSchool().getId() : null;
        assertCanReadQuizForCustomer(quiz, userSchoolId, user, quizId);

        Integer effectiveLimitedTime = limitedTime != null ? limitedTime : quiz.getTimeLimitSeconds();
        QuizSession session = QuizSession.builder()
                .quiz(quiz)
                .user(user)
                .startTime(LocalDateTime.now(ZoneOffset.UTC))
                .limitedTime(effectiveLimitedTime)
                .build();
        session = quizSessionRepository.save(session);

        List<Question> questions = questionRepository.findActiveByQuizId(uuid);

        return QuizStartResponse.builder()
                .sessionId(session.getSessionId().toString())
                .quizId(quiz.getQuizId().toString())
                .title(quiz.getTitle())
                .questions(questions.stream().map(this::mapToQuestionResponse).collect(Collectors.toList()))
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public QuizStartResponse resumeQuiz(UUID sessionId, UUID userId) {
        QuizSession session = quizSessionRepository.findBySessionId(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lượt làm quiz: " + sessionId));
        if (session.getUser() == null || !session.getUser().getUid().equals(userId)) {
            throw new InvalidRequestException("Bạn không có quyền mở phiên làm bài này");
        }
        Quiz quiz = session.getQuiz();
        List<Question> questions = questionRepository.findActiveByQuizId(quiz.getQuizId());
        return QuizStartResponse.builder()
                .sessionId(session.getSessionId().toString())
                .quizId(quiz.getQuizId().toString())
                .title(quiz.getTitle())
                .questions(questions.stream().map(this::mapToQuestionResponse).collect(Collectors.toList()))
                .build();
    }

    @Override
    @Transactional
    public QuizSubmitResponse submitQuiz(QuizSubmitRequest request, UUID userId) {
        log.info("submitQuiz: sessionId={}, userId={}", request.getSessionId(), userId);
        UUID sessionUuid = parseUuid(request.getSessionId(), "sessionId");
        QuizSession session = quizSessionRepository.findBySessionId(sessionUuid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lượt làm quiz: " + request.getSessionId()));

        // Ownership check
        if (!session.getUser().getUid().equals(userId)) {
            throw new InvalidRequestException("Bạn không có quyền nộp bài cho phiên làm bài này");
        }

        // Already submitted check
        if (session.getEndTime() != null) {
            throw new InvalidRequestException("Quiz đã được nộp");
        }

        // Time limit check
        // if (session.getLimitedTime() != null && session.getStartTime() != null) {
        //     LocalDateTime deadline = session.getStartTime().plusSeconds(session.getLimitedTime());
        //     if (LocalDateTime.now().isAfter(deadline)) {
        //         throw new InvalidRequestException("Đã hết thời gian làm bài");
        //     }
        // }

        // Time limit check — 59s grace: deadline 11:06:00 accepts up to 11:06:59.999, rejects from 11:07:00
        if (session.getLimitedTime() != null && session.getStartTime() != null) {
            LocalDateTime rejectFrom = session.getStartTime()
                    .plusSeconds(session.getLimitedTime())
                    .plusSeconds(60);
            if (!LocalDateTime.now(ZoneOffset.UTC).isBefore(rejectFrom)) {
                throw new InvalidRequestException("Đã hết thời gian làm bài");
            }
        }

        // Load ordered questions
        List<Question> questions = questionRepository.findActiveByQuizId(session.getQuiz().getQuizId());

        // Score calculation — track by 0-based index
        List<AnswerDetailRequest> submittedAnswers = request.getAnswers() != null
                ? request.getAnswers()
                : List.of();
        int score = 0;
        List<Integer> correctAnswers = new ArrayList<>();
        List<Integer> wrongAnswers = new ArrayList<>();
        List<QuizAnswerDetail> answerDetails = new ArrayList<>();

        for (int i = 0; i < questions.size(); i++) {
            Question q = questions.get(i);
            Optional<AnswerDetailRequest> answerOpt = submittedAnswers.stream()
                    .filter(a -> a.getQuestionId() != null && a.getQuestionId().equals(q.getQuestionId().toString()))
                    .findFirst();

            if (answerOpt.isPresent()) {
                AnswerDetailRequest ans = answerOpt.get();
                boolean isCorrect = gradeAnswer(q, ans);
                if (isCorrect) {
                    score++;
                    correctAnswers.add(i);
                } else {
                    wrongAnswers.add(i);
                }

                String answerDataJson = null;
                if (ans.getAnswerData() != null) {
                    try {
                        answerDataJson = objectMapper.writeValueAsString(ans.getAnswerData());
                    } catch (Exception e) {
                        log.warn("Failed to serialize answerData for question {}", q.getQuestionId());
                    }
                }

                answerDetails.add(QuizAnswerDetail.builder()
                        .question(q)
                        .quizSession(session)
                        .answerData(answerDataJson)
                        .isCorrect(isCorrect)
                        .scoreEarned(isCorrect ? 1.0f : 0.0f)
                        .build());
            } else {
                // No answer submitted for this question — mark as wrong
                wrongAnswers.add(i);
            }
        }

        // Persist answer details
        session.getAnswerDetails().addAll(answerDetails);

        // Terminate session
        session.setEndTime(LocalDateTime.now(ZoneOffset.UTC));
        session.setScore((float) score);
        quizSessionRepository.save(session);
        gamificationService.recordProgress(userId.toString(), QuestType.QUIZ);

        int total = questions.size();
        double percentage = total > 0 ? (double) score / total * 100.0 : 0.0;

        return QuizSubmitResponse.builder()
                .resultId(session.getSessionId().toString())
                .score(score)
                .totalQuestions(total)
                .percentage(percentage)
                .startTime(session.getStartTime())
                .endTime(session.getEndTime())
                .correctAnswers(correctAnswers)
                .wrongAnswers(wrongAnswers)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<QuizHistoryResponse> getQuizHistory(UUID userId, Pageable pageable) {
        log.info("getQuizHistory: userId={}", userId);
        Page<QuizSession> page = quizSessionRepository.findCompletedByUserUid(userId, pageable);
        return mapToHistoryPaginatedResponse(page);
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<QuizHistoryResponse> getQuizHistory(UUID userId, UUID quizId, Pageable pageable) {
        if (quizId == null) return getQuizHistory(userId, pageable);
        log.info("getQuizHistory: userId={}, quizId={}", userId, quizId);
        Page<QuizSession> page = quizSessionRepository.findCompletedByUserUidAndQuizId(userId, quizId, pageable);
        return mapToHistoryPaginatedResponse(page);
    }

    @Override
    @Transactional(readOnly = true)
    public QuizSessionDetailResponse getSessionDetail(String sessionId, UUID userId) {
        log.info("getSessionDetail: sessionId={}, userId={}", sessionId, userId);
        UUID sessionUuid = parseUuid(sessionId, "sessionId");

        QuizSession session = quizSessionRepository.findBySessionId(sessionUuid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lượt làm quiz: " + sessionId));

        // Ownership check — skipped for admin (userId == null)
        if (userId != null && !session.getUser().getUid().equals(userId)) {
            throw new InvalidRequestException("Bạn không có quyền xem phiên làm bài này");
        }

        // Must be a completed session
        if (session.getEndTime() == null) {
            throw new InvalidRequestException("Phiên làm bài chưa hoàn thành");
        }

        Quiz quiz = session.getQuiz();

        // Load answer details — keyed by questionId for O(1) lookup
        List<QuizAnswerDetail> details = quizAnswerDetailRepository.findBySessionId(sessionUuid);
        Map<UUID, QuizAnswerDetail> detailByQuestion = details.stream()
                .collect(Collectors.toMap(
                        d -> d.getQuestion().getQuestionId(),
                        d -> d,
                        (a, b) -> a  // keep first if duplicate (should not happen)
                ));

        // Iterate active questions in creation order
        List<Question> questions = questionRepository.findActiveByQuizId(quiz.getQuizId());
        List<QuizSessionDetailResponse.QuestionResultItem> items = questions.stream()
                .map(q -> {
                    QuizAnswerDetail detail = detailByQuestion.get(q.getQuestionId());
                    JsonNode submittedAnswer = null;
                    if (detail != null && detail.getAnswerData() != null) {
                        submittedAnswer = deserializeJsonNode(detail.getAnswerData());
                    }
                    return QuizSessionDetailResponse.QuestionResultItem.builder()
                            .questionId(q.getQuestionId().toString())
                            .content(q.getContent())
                            .questionType(q.getQuestionType() != null ? q.getQuestionType() : QuestionType.MULTIPLE_CHOICE)
                            .questionData(deserializeJsonNode(q.getQuestionData()))
                            .submittedAnswer(submittedAnswer)
                            .isCorrect(detail != null && Boolean.TRUE.equals(detail.getIsCorrect()))
                            .explanation(q.getExplanation())
                            .build();
                })
                .collect(Collectors.toList());

        int score = session.getScore() != null ? session.getScore().intValue() : 0;
        int total = questions.size();
        double percentage = total > 0 ? (double) score / total * 100.0 : 0.0;

        return QuizSessionDetailResponse.builder()
                .sessionId(session.getSessionId().toString())
                .quizId(quiz.getQuizId().toString())
                .quizTitle(quiz.getTitle())
                .score(score)
                .totalQuestions(total)
                .percentage(percentage)
                .limitedTime(session.getLimitedTime())
                .startedAt(session.getStartTime() != null ? session.getStartTime().toString() : null)
                .completedAt(session.getEndTime().toString())
                .questions(items)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<QuizHistoryResponse> getAllUsersQuizHistory(Pageable pageable) {
        log.info("getAllUsersQuizHistory");
        Page<QuizSession> page = quizSessionRepository.findAllCompleted(pageable);
        return mapToHistoryPaginatedResponse(page);
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<QuizHistoryResponse> getQuizHistoryByUserId(String userId, Pageable pageable) {
        log.info("getQuizHistoryByUserId: userId={}", userId);
        UUID uid = parseUuid(userId, "userId");
        userRepository.findById(uid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng: " + userId));
        Page<QuizSession> page = quizSessionRepository.findCompletedByUserUidForAdmin(uid, pageable);
        return mapToHistoryPaginatedResponse(page);
    }

    // ==================== Staff ====================

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<QuizStaffResponse> getAllQuizzesForStaff(String search, String era, Pageable pageable, String role) {
        log.info("getAllQuizzesForStaff: search={}, era={}, role={}", search, era, role);
        EventEra eraEnum = parseEra(era);
        UUID schoolId = resolveCurrentStaffSchoolId(role);
        Page<Quiz> page = quizRepository.findAllForStaff(normalize(search), eraEnum, false, schoolId, pageable);
        return mapToStaffPaginatedResponse(page);
    }

    @Override
    @Transactional(readOnly = true)
    public QuizStaffResponse getQuizByIdForStaff(String quizId) {
        log.info("getQuizByIdForStaff: quizId={}", quizId);
        Quiz quiz = quizRepository.findById(parseUuid(quizId, "quizId"))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy quiz: " + quizId));
        assertCanReadQuizForStaff(quiz, quizId);
        return mapToStaffResponse(quiz);
    }

    @Override
    @Transactional
    public QuizStaffResponse createQuiz(CreateQuizRequest request, UUID userId) {
        log.info("createQuiz: title={}, userId={}", request.getTitle(), userId);

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng: " + userId));

        HistoricalContext context = historicalContextRepository.findById(parseUuid(request.getContextId(), "contextId"))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử: " + request.getContextId()));

        assertCanCreateQuizInContext(context, user);
        UUID scopeSchoolId = resolveContextSchoolId(context);
        if (quizRepository.existsActiveByTitleInScope(request.getTitle(), scopeSchoolId)) {
            throw new DataConflictException("Quiz với tiêu đề này đã tồn tại: " + request.getTitle());
        }

        Integer timeLimitSeconds = request.getTimeLimitSeconds();
        if (timeLimitSeconds != null) {
            validateTimeLimitSeconds(timeLimitSeconds);
        }

        Quiz quiz = Quiz.builder()
                .title(request.getTitle())
                .historicalContext(context)
                .createdBy(user)
                .isPublished(Boolean.TRUE.equals(request.getIsPublished()))
                .timeLimitSeconds(timeLimitSeconds)
                .build();
        quiz = quizRepository.save(quiz);

        // Save each question scoped to the quiz's school (NULL for global, school for local) and link in order
        if (request.getQuestions() != null) {
            int orderIndex = 0;
            for (QuestionRequest qr : request.getQuestions()) {
                Question q = buildQuestion(qr);
                q.setSchool(context.getSchool());
                linkQuestion(quiz, questionRepository.save(q), orderIndex++);
            }
        }

        return mapToStaffResponse(quiz);
    }

    @Override
    @Transactional
    public QuizStaffResponse updateQuiz(String quizId, UpdateQuizRequest request) {
        log.info("updateQuiz: quizId={}", quizId);
        Quiz quiz = quizRepository.findById(parseUuid(quizId, "quizId"))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy quiz: " + quizId));
        assertCanModifyQuiz(quiz);

        HistoricalContext targetContext = quiz.getHistoricalContext();
        if (request.getContextId() != null && !request.getContextId().isBlank()) {
            targetContext = historicalContextRepository
                    .findById(parseUuid(request.getContextId(), "contextId"))
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử: " + request.getContextId()));
            assertCanMoveQuizToContext(quiz, targetContext);
            quiz.setHistoricalContext(targetContext);
        }

        if (request.getTitle() != null && !request.getTitle().isBlank()) {
            String newTitle = request.getTitle().trim();
            UUID scopeSchoolId = resolveContextSchoolId(targetContext);
            if (!newTitle.equalsIgnoreCase(quiz.getTitle()) &&
                    quizRepository.existsActiveByTitleInScopeAndQuizIdNot(newTitle, scopeSchoolId, quiz.getQuizId())) {
                throw new DataConflictException("Quiz với tiêu đề này đã tồn tại: " + newTitle);
            }
            quiz.setTitle(newTitle);
        }

        if (request.getIsPublished() != null) {
            quiz.setIsPublished(request.getIsPublished());
        }

        if (request.getTimeLimitSeconds() != null) {
            if (request.getTimeLimitSeconds() == 0) {
                quiz.setTimeLimitSeconds(null);
            } else {
                validateTimeLimitSeconds(request.getTimeLimitSeconds());
                quiz.setTimeLimitSeconds(request.getTimeLimitSeconds());
            }
        }

        quiz = quizRepository.save(quiz);
        return mapToStaffResponse(quiz);
    }

    @Override
    @Transactional
    public void deleteQuiz(String quizId) {
        log.info("deleteQuiz: quizId={}", quizId);
        Quiz quiz = quizRepository.findById(parseUuid(quizId, "quizId"))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy quiz: " + quizId));
        assertCanModifyQuiz(quiz);
        if (cascadeSoftDeleteHelper != null) {
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
            cascadeSoftDeleteHelper.softDeleteAssignmentsByTypeAndTarget(AssignmentType.QUIZ_TEST, quiz.getQuizId(), now);
        }
        quizRepository.delete(quiz);
    }

    @Override
    @Transactional
    public void softDeleteQuiz(String quizId) {
        log.info("softDeleteQuiz: quizId={}", quizId);
        Quiz quiz = quizRepository.findById(parseUuid(quizId, "quizId"))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy quiz: " + quizId));
        assertCanModifyQuiz(quiz);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        quiz.setDeletedAt(now);
        quizRepository.save(quiz);
        if (cascadeSoftDeleteHelper != null) {
            cascadeSoftDeleteHelper.softDeleteQuizSessions(quiz.getQuizId(), now);
            cascadeSoftDeleteHelper.softDeleteAssignmentsByTypeAndTarget(AssignmentType.QUIZ_TEST, quiz.getQuizId(), now);
        }
    }

    @Override
    @Transactional
    public QuestionResponse addQuestion(String quizId, QuestionRequest request) {
        log.info("addQuestion: quizId={}", quizId);
        Quiz quiz = quizRepository.findById(parseUuid(quizId, "quizId"))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy quiz: " + quizId));
        assertCanModifyQuiz(quiz);
        Question question = buildQuestion(request);
        question.setSchool(resolveQuizSchool(quiz));
        question = questionRepository.save(question);
        linkQuestion(quiz, question, quizQuestionRepository.findMaxOrderIndex(quiz.getQuizId()) + 1);
        return mapToQuestionResponse(question);
    }

    @Override
    @Transactional
    public void updateQuestion(String quizId, String questionId, QuestionRequest request) {
        log.info("updateQuestion: quizId={}, questionId={}", quizId, questionId);
        // Validate quiz exists and caller has write permission
        UUID quizUuid = parseUuid(quizId, "quizId");
        Quiz quiz = quizRepository.findById(quizUuid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy quiz: " + quizId));
        assertCanModifyQuiz(quiz);

        Question question = questionRepository.findById(parseUuid(questionId, "questionId"))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy câu hỏi: " + questionId));
        if (question.getDeletedAt() != null) {
            throw new ResourceNotFoundException("Không tìm thấy câu hỏi: " + questionId);
        }

        if (!quizQuestionRepository.existsByQuiz_QuizIdAndQuestion_QuestionId(quizUuid, question.getQuestionId())) {
            throw new InvalidRequestException("Câu hỏi không thuộc về quiz: " + quizId);
        }

        assertCanModifyQuestionInQuiz(quiz, question);

        if (request.getContent() != null && !request.getContent().isBlank()) {
            question.setContent(request.getContent());
        }
        validateEffectiveQuestionData(question, request);
        if (request.getExplanation() != null) {
            question.setExplanation(request.getExplanation());
        }
        if (request.getQuestionType() != null) {
            question.setQuestionType(request.getQuestionType());
        }
        if (request.getQuestionData() != null) {
            question.setQuestionData(serializeJsonNode(request.getQuestionData()));
        }
        if (request.getDifficulty() != null) {
            question.setDifficulty(request.getDifficulty());
        }

        questionRepository.save(question);
    }

    @Override
    @Transactional
    public void deleteQuestion(String quizId, String questionId) {
        log.info("deleteQuestion: quizId={}, questionId={}", quizId, questionId);
        // Questions live in the bank and may be shared, so removing one from a quiz only drops the link
        unlinkQuestionFromQuiz(quizId, questionId);
    }

    // ==================== Import ====================

    /**
     * Import one quiz from a CSV of question rows. The quiz title and context come from the
     * upload form, not from the file.
     *
     * <p>CSV format (header required; lines starting with '#' are comments):
     * <pre>level,questionType,questionContent,option1..option6,correctAnswer,caseSensitive,trimWhitespace,explanation</pre>
     * Required columns: level, questionContent. questionType defaults to MULTIPLE_CHOICE.
     * Legacy {@code title}/{@code contextId} columns, if present, are ignored.
     *
     * <p>All-or-nothing: title and context are checked before the file is read, then every row
     * is parsed and validated. If any row is invalid, a single 400 lists every bad row and
     * nothing is saved. The quiz is created as a draft.
     */
    @Override
    @Transactional
    public QuizStaffResponse importQuizFromCsv(MultipartFile file, String contextId, String title, UUID userId) {
        log.info("importQuizFromCsv: contextId={}, filename={}, size={}", contextId,
                file != null ? file.getOriginalFilename() : null, file != null ? file.getSize() : 0);

        // ── 1. Form fields (checked before the file so nothing is parsed for a doomed request) ──
        String quizTitle = title == null ? "" : title.trim();
        if (quizTitle.isEmpty()) {
            throw new InvalidRequestException("Tên quiz không được để trống");
        }
        // Checked up front: a DB length violation would mark the transaction rollback-only
        if (quizTitle.length() > QUIZ_TITLE_MAX_LENGTH) {
            throw new InvalidRequestException("title dài " + quizTitle.length() + " ký tự, tối đa "
                    + QUIZ_TITLE_MAX_LENGTH + " ký tự");
        }

        String contextIdStr = contextId == null ? "" : contextId.trim();
        UUID contextUuid;
        try {
            contextUuid = UUID.fromString(contextIdStr);
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("contextId không phải là UUID hợp lệ: '" + contextIdStr + "'");
        }
        HistoricalContext context = historicalContextRepository.findById(contextUuid)
                .filter(c -> c.getDeletedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy bối cảnh lịch sử với ID: " + contextIdStr));

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng: " + userId));
        assertCanCreateQuizInContext(context, user);

        UUID scopeSchoolId = resolveContextSchoolId(context);
        if (quizRepository.existsActiveByTitleInScope(quizTitle, scopeSchoolId)) {
            throw new DataConflictException("Quiz với tiêu đề '" + quizTitle + "' đã tồn tại");
        }

        // ── 2. Parse and validate every row, collecting all errors ──────────────
        List<QuestionRequest> questionRequests = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (CSVRecord row : quizCsvFileReader.read(file)) {
            try {
                // Parser errors are already prefixed with the question label
                QuestionRequest request = quizCsvRowParser.parse(row);
                try {
                    questionDataValidator.validate(request.getQuestionType(), request.getQuestionData());
                } catch (InvalidRequestException e) {
                    throw new InvalidRequestException(QuizCsvFileReader.lineLabel(row) + ": " + e.getMessage());
                }
                questionRequests.add(request);
            } catch (InvalidRequestException e) {
                errors.add(e.getMessage());
            }
        }
        if (!errors.isEmpty()) {
            throw new InvalidRequestException("File có " + errors.size() + " câu hỏi lỗi, chưa lưu câu nào:\n"
                    + String.join("\n", errors));
        }

        // ── 3. Save the draft quiz and its questions in file order ──────────────
        Quiz quiz = quizRepository.save(Quiz.builder()
                .title(quizTitle)
                .historicalContext(context)
                .createdBy(user)
                .isPublished(false)
                .build());

        int orderIndex = 0;
        for (QuestionRequest request : questionRequests) {
            Question q = buildQuestion(request);
            q.setSchool(context.getSchool());
            linkQuestion(quiz, questionRepository.save(q), orderIndex++);
        }

        log.info("importQuizFromCsv complete: quizId={} questions={}", quiz.getQuizId(), questionRequests.size());
        return mapToStaffResponse(quiz);
    }

    // ==================== Private Helpers ====================

    /**
     * Re-validates the (type, data) pair a partial update would leave on the question,
     * so a type-only change cannot keep data shaped for the previous type.
     */
    private void validateEffectiveQuestionData(Question question, QuestionRequest request) {
        if (request.getQuestionType() == null && request.getQuestionData() == null) {
            return;
        }
        QuestionType effectiveType = request.getQuestionType() != null
                ? request.getQuestionType()
                : (question.getQuestionType() != null ? question.getQuestionType() : QuestionType.MULTIPLE_CHOICE);
        JsonNode effectiveData = request.getQuestionData() != null
                ? request.getQuestionData()
                : deserializeJsonNode(question.getQuestionData());
        questionDataValidator.validate(effectiveType, effectiveData);
    }

    private void linkQuestion(Quiz quiz, Question question, int orderIndex) {
        quizQuestionRepository.save(QuizQuestion.builder()
                .quiz(quiz)
                .question(question)
                .orderIndex(orderIndex)
                .build());
    }

    private Question buildQuestion(QuestionRequest request) {
        if (request.getDifficulty() == null) {
            throw new InvalidRequestException("Yêu cầu độ khó (difficulty)");
        }
        QuestionType type = request.getQuestionType() != null
                ? request.getQuestionType() : QuestionType.MULTIPLE_CHOICE;
        questionDataValidator.validate(type, request.getQuestionData());
        return Question.builder()
                .content(request.getContent())
                .explanation(request.getExplanation())
                .questionType(type)
                .difficulty(request.getDifficulty())
                .questionData(serializeJsonNode(request.getQuestionData()))
                .build();
    }

    private QuizCustomerResponse mapToCustomerResponse(Quiz quiz, long playCount) {
        HistoricalContext ctx = quiz.getHistoricalContext();
        return QuizCustomerResponse.builder()
                .quizId(quiz.getQuizId().toString())
                .title(quiz.getTitle())
                .era(ctx != null && ctx.getEra() != null ? ctx.getEra().name() : null)
                .playCount((int) playCount)
                .contextTitle(ctx != null ? ctx.getName() : null)
                .timeLimitSeconds(quiz.getTimeLimitSeconds())
                .build();
    }

    private PaginatedResponse<QuizStaffResponse> mapToStaffPaginatedResponse(Page<Quiz> page) {
        List<Quiz> quizzes = page.getContent();
        if (quizzes.isEmpty()) {
            return toPaginatedResponse(page.map(q -> null));
        }
        List<UUID> quizIds = quizzes.stream().map(Quiz::getQuizId).toList();
        Map<UUID, Long> playCountMap = new java.util.HashMap<>();
        for (Object[] row : quizSessionRepository.countCompletedByQuizIds(quizIds)) {
            playCountMap.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        Map<UUID, List<Question>> questionsByQuizId = new java.util.HashMap<>();
        for (Object[] row : questionRepository.findActiveByQuizIds(quizIds)) {
            UUID qId = (UUID) row[0];
            Question question = (Question) row[1];
            questionsByQuizId.computeIfAbsent(qId, k -> new ArrayList<>()).add(question);
        }
        return toPaginatedResponse(page.map(q -> mapToStaffResponse(
                q,
                playCountMap.getOrDefault(q.getQuizId(), 0L),
                questionsByQuizId.getOrDefault(q.getQuizId(), List.of()))));
    }

    private QuizStaffResponse mapToStaffResponse(Quiz quiz) {
        long playCount = quizSessionRepository.countCompletedByQuiz(quiz.getQuizId());
        List<Question> questions = questionRepository.findActiveByQuizId(quiz.getQuizId());
        return mapToStaffResponse(quiz, playCount, questions);
    }

    private QuizStaffResponse mapToStaffResponse(Quiz quiz, long playCount, List<Question> questions) {
        HistoricalContext ctx = quiz.getHistoricalContext();

        return QuizStaffResponse.builder()
                .quizId(quiz.getQuizId().toString())
                .title(quiz.getTitle())
                .era(ctx != null && ctx.getEra() != null ? ctx.getEra().name() : null)
                .playCount((int) playCount)
                .contextId(ctx != null ? ctx.getContextId().toString() : null)
                .contextTitle(ctx != null ? ctx.getName() : null)
                .createdBy(quiz.getCreatedBy() != null ? quiz.getCreatedBy().getUserName() : null)
                .createdDate(quiz.getCreatedAt())
                .updatedDate(quiz.getUpdatedAt())
                .isPublished(quiz.getIsPublished())
                .timeLimitSeconds(quiz.getTimeLimitSeconds())
                .status(buildStatus(quiz.getIsPublished(), quiz.getDeletedAt()))
                .questions(questions.stream().map(this::mapToStaffQuestionDetail).collect(Collectors.toList()))
                .build();
    }

    private ContentStatus buildStatus(Boolean isPublished, LocalDateTime deletedAt) {
        if (deletedAt != null) {
            return ContentStatus.INACTIVE;
        }
        if (!Boolean.TRUE.equals(isPublished)) {
            return ContentStatus.DRAFT;
        }
        return ContentStatus.ACTIVE;
    }

    private void validateTimeLimitSeconds(int seconds) {
        if (seconds < 60) {
            throw new InvalidRequestException("Thời gian làm bài tối thiểu là 60 giây (1 phút)");
        }
        if (seconds > 10_800) {
            throw new InvalidRequestException("Thời gian làm bài tối đa là 10800 giây (3 giờ)");
        }
    }

    private boolean isContentManager(String role) {
        return role != null && (
                "CONTENT_ADMIN".equalsIgnoreCase(role)
                        || "SYSTEM_ADMIN".equalsIgnoreCase(role)
                        || "STAFF".equalsIgnoreCase(role)
                        || "ADMIN".equalsIgnoreCase(role)
        );
    }

    private QuestionResponse mapToQuestionResponse(Question q) {
        return QuestionResponse.builder()
                .questionId(q.getQuestionId().toString())
                .content(q.getContent())
                .questionType(q.getQuestionType() != null ? q.getQuestionType() : QuestionType.MULTIPLE_CHOICE)
                .difficulty(q.getDifficulty())
                .questionData(sanitizeQuestionDataForLearner(q))
                .explanation(q.getExplanation())
                .build();
    }

    private QuestionResponse mapToStaffQuestionDetail(Question q) {
        return QuestionResponse.builder()
                .questionId(q.getQuestionId().toString())
                .content(q.getContent())
                .questionType(q.getQuestionType() != null ? q.getQuestionType() : QuestionType.MULTIPLE_CHOICE)
                .difficulty(q.getDifficulty())
                .questionData(deserializeJsonNode(q.getQuestionData()))
                .explanation(q.getExplanation())
                .build();
    }

    /** Strip correct-answer fields before sending questionData to learners. */
    private JsonNode sanitizeQuestionDataForLearner(Question q) {
        if (q.getQuestionData() == null) return null;
        QuestionType type = q.getQuestionType() != null ? q.getQuestionType() : QuestionType.MULTIPLE_CHOICE;
        return switch (type) {
            case FILL_IN_BLANK ->
                // acceptedAnswers must not leak; learner needs only content + type
                null;
            case MATCHING -> {
                // Keep left/right items for display, strip correctPairs
                try {
                    MatchingQuestionData data = objectMapper.readValue(q.getQuestionData(), MatchingQuestionData.class);
                    MatchingQuestionData safe = MatchingQuestionData.builder()
                            .leftItems(data.getLeftItems())
                            .rightItems(data.getRightItems())
                            .build();
                    yield objectMapper.valueToTree(safe);
                } catch (Exception e) {
                    log.warn("Failed to sanitize matching questionData for question {}", q.getQuestionId());
                    yield null;
                }
            }
            case MULTIPLE_CHOICE -> {
                // Keep options for display, strip correctOptionIds
                try {
                    JsonNode node = objectMapper.readTree(q.getQuestionData());
                    ObjectNode safe = objectMapper.createObjectNode();
                    if (node.has("options")) safe.set("options", node.get("options"));
                    yield safe;
                } catch (Exception e) {
                    log.warn("Failed to sanitize MC questionData for question {}", q.getQuestionId());
                    yield null;
                }
            }
        };
    }

    private QuestionBankResponse mapToBankResponse(Question q, boolean assignedToQuiz) {
        return QuestionBankResponse.builder()
                .questionId(q.getQuestionId().toString())
                .content(q.getContent())
                .explanation(q.getExplanation())
                .questionType(q.getQuestionType() != null ? q.getQuestionType() : QuestionType.MULTIPLE_CHOICE)
                .difficulty(q.getDifficulty())
                .questionData(deserializeJsonNode(q.getQuestionData()))
                .assignedToQuiz(assignedToQuiz)
                .build();
    }

    private PaginatedResponse<QuizHistoryResponse> mapToHistoryPaginatedResponse(Page<QuizSession> page) {
        List<QuizSession> sessions = page.getContent();
        if (sessions.isEmpty()) {
            return toPaginatedResponse(page.map(s -> null));
        }
        List<UUID> quizIds = sessions.stream()
                .map(QuizSession::getQuiz)
                .filter(java.util.Objects::nonNull)
                .map(Quiz::getQuizId)
                .distinct()
                .toList();
        Map<UUID, Integer> questionCountMap = new java.util.HashMap<>();
        if (!quizIds.isEmpty()) {
            for (Object[] row : questionRepository.countActiveByQuizIds(quizIds)) {
                questionCountMap.put((UUID) row[0], ((Number) row[1]).intValue());
            }
        }
        return toPaginatedResponse(page.map(s -> mapToHistoryResponse(s, questionCountMap)));
    }

    private QuizHistoryResponse mapToHistoryResponse(QuizSession session, Map<UUID, Integer> questionCountMap) {
        Quiz quiz = session.getQuiz();
        int totalQuestions = quiz != null
                ? questionCountMap.getOrDefault(quiz.getQuizId(), 0)
                : 0;
        int score = session.getScore() != null ? session.getScore().intValue() : 0;
        double percentage = totalQuestions > 0 ? (double) score / totalQuestions * 100.0 : 0.0;

        return QuizHistoryResponse.builder()
                .sessionId(session.getSessionId().toString())
                .quizId(quiz != null ? quiz.getQuizId().toString() : null)
                .quizTitle(quiz != null ? quiz.getTitle() : null)
                .score(score)
                .totalQuestions(totalQuestions)
                .percentage(percentage)
                .completedAt(session.getEndTime() != null ? session.getEndTime().toString() : null)
                .build();
    }

    private <T> PaginatedResponse<T> toPaginatedResponse(Page<T> page) {
        return PaginatedResponse.<T>builder()
                .content(page.getContent())
                .currentPage(page.getNumber() + 1)
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .hasNext(page.hasNext())
                .hasPrevious(page.hasPrevious())
                .build();
    }

    private String serializeJsonNode(JsonNode node) {
        if (node == null) return null;
        try {
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            log.warn("Failed to serialize JsonNode", e);
            throw new InvalidRequestException("Định dạng dữ liệu câu hỏi không hợp lệ");
        }
    }

    private JsonNode deserializeJsonNode(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            log.warn("Failed to deserialize JsonNode: {}", json);
            return null;
        }
    }

    // ==================== Answer Grading ====================

    private boolean gradeAnswer(Question question, AnswerDetailRequest answer) {
        QuestionType type = question.getQuestionType() != null
                ? question.getQuestionType() : QuestionType.MULTIPLE_CHOICE;
        return switch (type) {
            case FILL_IN_BLANK -> gradeFillInBlank(question, answer);
            case MATCHING -> gradeMatching(question, answer);
            case MULTIPLE_CHOICE -> gradeMultipleChoice(question, answer);
        };
    }

    private boolean gradeMultipleChoice(Question question, AnswerDetailRequest answer) {
        if (question.getQuestionData() == null || answer.getAnswerData() == null) return false;
        try {
            MultipleChoiceQuestionData qData = objectMapper.readValue(
                    question.getQuestionData(), MultipleChoiceQuestionData.class);
            MultipleChoiceAnswerData aData = objectMapper.treeToValue(
                    answer.getAnswerData(), MultipleChoiceAnswerData.class);
            if (aData.getSelectedOptionIds() == null || qData.getCorrectOptionIds() == null) return false;
            return aData.getSelectedOptionIds().size() == qData.getCorrectOptionIds().size()
                    && aData.getSelectedOptionIds().containsAll(qData.getCorrectOptionIds());
        } catch (Exception e) {
            log.warn("Failed to grade MC for question {}", question.getQuestionId(), e);
            return false;
        }
    }

    private boolean gradeFillInBlank(Question question, AnswerDetailRequest answer) {
        if (question.getQuestionData() == null || answer.getAnswerData() == null) return false;
        try {
            FillInBlankQuestionData qData = objectMapper.readValue(
                    question.getQuestionData(), FillInBlankQuestionData.class);
            FillInBlankAnswerData aData = objectMapper.treeToValue(
                    answer.getAnswerData(), FillInBlankAnswerData.class);
            if (aData.getAnswers() == null || aData.getAnswers().isEmpty()) return false;

            String submitted = aData.getAnswers().get(0);
            if (qData.isTrimWhitespace() && submitted != null) submitted = submitted.trim();

            if (submitted == null) return false;
            for (String accepted : qData.getAcceptedAnswers()) {
                String target = qData.isTrimWhitespace() ? accepted.trim() : accepted;
                boolean match = qData.isCaseSensitive()
                        ? submitted.equals(target)
                        : submitted.equalsIgnoreCase(target);
                if (match) return true;
            }
            return false;
        } catch (Exception e) {
            log.warn("Failed to grade FillInBlank for question {}", question.getQuestionId(), e);
            return false;
        }
    }

    private boolean gradeMatching(Question question, AnswerDetailRequest answer) {
        if (question.getQuestionData() == null || answer.getAnswerData() == null) return false;
        try {
            MatchingQuestionData qData = objectMapper.readValue(
                    question.getQuestionData(), MatchingQuestionData.class);
            MatchingAnswerData aData = objectMapper.treeToValue(
                    answer.getAnswerData(), MatchingAnswerData.class);
            if (aData.getPairs() == null || qData.getCorrectPairs() == null) return false;
            if (aData.getPairs().size() != qData.getCorrectPairs().size()) return false;

            // All-or-nothing: every correct pair must appear exactly in submitted pairs
            for (MatchingPair correct : qData.getCorrectPairs()) {
                boolean found = aData.getPairs().stream().anyMatch(p ->
                        correct.getLeftId().equals(p.getLeftId())
                        && correct.getRightId().equals(p.getRightId()));
                if (!found) return false;
            }
            return true;
        } catch (Exception e) {
            log.warn("Failed to grade Matching for question {}", question.getQuestionId(), e);
            return false;
        }
    }

    // ==================== Question Bank ====================

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<QuestionBankResponse> getQuestionBank(String questionType, String difficulty,
                                                                   String search, Pageable pageable) {
        QuestionType typeEnum = null;
        if (questionType != null && !questionType.isBlank()) {
            try {
                typeEnum = QuestionType.valueOf(questionType.toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new InvalidRequestException("Loại câu hỏi không hợp lệ: " + questionType);
            }
        }
        Page<Question> page = questionRepository.findAllForBank(
                typeEnum, parseDifficulty(difficulty), normalize(search), pageable);
        if (page.isEmpty()) {
            return toPaginatedResponse(page.map(q -> mapToBankResponse(q, false)));
        }
        // One lookup for the whole page; links to soft-deleted quizzes do not count
        Set<UUID> linked = quizQuestionRepository.findActivelyLinkedQuestionIds(
                page.getContent().stream().map(Question::getQuestionId).toList());
        return toPaginatedResponse(page.map(q -> mapToBankResponse(q, linked.contains(q.getQuestionId()))));
    }

    @Override
    @Transactional
    public QuestionBankResponse createBankQuestion(QuestionRequest request) {
        log.info("createBankQuestion: type={}", request.getQuestionType());
        Question question = buildQuestion(request);
        question = questionRepository.save(question);
        return mapToBankResponse(question, false);
    }

    @Override
    @Transactional
    public QuestionBankResponse updateBankQuestion(String questionId, QuestionRequest request) {
        log.info("updateBankQuestion: questionId={}", questionId);
        Question question = questionRepository.findById(parseUuid(questionId, "questionId"))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy câu hỏi: " + questionId));
        if (question.getDeletedAt() != null) {
            throw new ResourceNotFoundException("Câu hỏi đã bị xóa: " + questionId);
        }
        if (question.getSchool() != null) {
            throw new ResourceNotFoundException("Không tìm thấy câu hỏi trong ngân hàng chung: " + questionId);
        }
        if (request.getContent() != null && !request.getContent().isBlank()) {
            question.setContent(request.getContent());
        }
        validateEffectiveQuestionData(question, request);
        if (request.getExplanation() != null) {
            question.setExplanation(request.getExplanation());
        }
        if (request.getQuestionType() != null) {
            question.setQuestionType(request.getQuestionType());
        }
        if (request.getQuestionData() != null) {
            question.setQuestionData(serializeJsonNode(request.getQuestionData()));
        }
        if (request.getDifficulty() != null) {
            question.setDifficulty(request.getDifficulty());
        }
        question = questionRepository.save(question);
        UUID id = question.getQuestionId();
        return mapToBankResponse(question, quizQuestionRepository.findActivelyLinkedQuestionIds(List.of(id)).contains(id));
    }

    @Override
    @Transactional
    public void softDeleteBankQuestion(String questionId) {
        log.info("softDeleteBankQuestion: questionId={}", questionId);
        Question question = questionRepository.findById(parseUuid(questionId, "questionId"))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy câu hỏi: " + questionId));
        if (question.getSchool() != null) {
            throw new ResourceNotFoundException("Không tìm thấy câu hỏi trong ngân hàng chung: " + questionId);
        }
        question.setDeletedAt(LocalDateTime.now(ZoneOffset.UTC));
        questionRepository.save(question);
    }

    @Override
    @Transactional
    public void attachQuestionToQuiz(String quizId, String questionId) {
        log.info("attachQuestionToQuiz: quizId={}, questionId={}", quizId, questionId);
        UUID quizUuid = parseUuid(quizId, "quizId");
        UUID questionUuid = parseUuid(questionId, "questionId");

        Quiz quiz = quizRepository.findById(quizUuid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy quiz: " + quizId));
        assertCanModifyQuiz(quiz);
        Question question = questionRepository.findById(questionUuid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy câu hỏi: " + questionId));

        if (question.getDeletedAt() != null) {
            throw new InvalidRequestException("Không thể thêm câu hỏi đã bị xóa vào quiz");
        }
        UUID quizSchoolId = resolveQuizSchoolId(quiz);
        UUID questionSchoolId = question.getSchool() != null ? question.getSchool().getId() : null;
        if (questionSchoolId != null && !questionSchoolId.equals(quizSchoolId)) {
            throw new InvalidRequestException("Không thể gắn câu hỏi nội bộ của trường khác vào bộ đề này");
        }
        if (quizQuestionRepository.existsByQuiz_QuizIdAndQuestion_QuestionId(quizUuid, questionUuid)) {
            throw new DataConflictException("Câu hỏi đã được liên kết với quiz này");
        }

        int nextOrder = quizQuestionRepository.findMaxOrderIndex(quizUuid) + 1;
        QuizQuestion link = QuizQuestion.builder()
                .quiz(quiz)
                .question(question)
                .orderIndex(nextOrder)
                .build();
        try {
            quizQuestionRepository.save(link);
        } catch (DataIntegrityViolationException e) {
            throw new DataConflictException("Câu hỏi đã được liên kết với quiz này");
        }
    }

    @Override
    @Transactional
    public void unlinkQuestionFromQuiz(String quizId, String questionId) {
        log.info("unlinkQuestionFromQuiz: quizId={}, questionId={}", quizId, questionId);
        UUID quizUuid = parseUuid(quizId, "quizId");
        UUID questionUuid = parseUuid(questionId, "questionId");

        Quiz quiz = quizRepository.findById(quizUuid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy quiz: " + quizId));
        assertCanModifyQuiz(quiz);
        questionRepository.findById(questionUuid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy câu hỏi: " + questionId));

        QuizQuestionId linkId = new QuizQuestionId(quizUuid, questionUuid);
        QuizQuestion link = quizQuestionRepository.findById(linkId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Câu hỏi chưa được liên kết với quiz này"));
        quizQuestionRepository.delete(link);
    }

    private UUID parseUuid(String id, String fieldName) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("Không hợp lệ " + fieldName + " không hợp lệ: " + id);
        }
    }

    private String normalize(String search) {
        return (search == null || search.isBlank()) ? null : search.trim();
    }

    // ==================== Multi-Tenant Isolation Helpers ====================

    private UUID resolveUserSchoolId(UUID userId) {
        if (userId == null) {
            return null;
        }
        return userRepository.findById(userId)
                .map(User::getSchool)
                .map(School::getId)
                .orElse(null);
    }

    private UUID resolveContextSchoolId(HistoricalContext context) {
        return (context != null && context.getSchool() != null) ? context.getSchool().getId() : null;
    }

    private School resolveQuizSchool(Quiz quiz) {
        return (quiz != null && quiz.getHistoricalContext() != null)
                ? quiz.getHistoricalContext().getSchool()
                : null;
    }

    private UUID resolveQuizSchoolId(Quiz quiz) {
        return quiz != null ? resolveContextSchoolId(quiz.getHistoricalContext()) : null;
    }

    private void assertCanModifyQuestionInQuiz(Quiz quiz, Question question) {
        UUID quizSchoolId = resolveQuizSchoolId(quiz);
        UUID questionSchoolId = question.getSchool() != null ? question.getSchool().getId() : null;

        if (quizSchoolId != null) {
            if (questionSchoolId == null) {
                throw new AccessDeniedException(
                        "Không thể chỉnh sửa câu hỏi thuộc ngân hàng chung của hệ thống từ bộ đề của trường");
            }
            if (!quizSchoolId.equals(questionSchoolId)) {
                throw new AccessDeniedException("Bạn không có quyền chỉnh sửa câu hỏi thuộc trường khác");
            }
            if (quizQuestionRepository.existsLinkOutsideSchool(question.getQuestionId(), quizSchoolId)) {
                throw new AccessDeniedException(
                        "Không thể chỉnh sửa câu hỏi đang được dùng chung bởi bộ đề hệ thống hoặc trường khác");
            }
        }
    }

    private boolean isSchoolScopedStaffRole(String role) {
        return "TEACHER".equalsIgnoreCase(role) || "SCHOOL_ADMIN".equalsIgnoreCase(role);
    }

    private UUID resolveCurrentStaffSchoolId(String role) {
        if (!isSchoolScopedStaffRole(role)) {
            return null;
        }
        String uid = SecurityUtils.getUserId();
        if (uid == null) {
            return null;
        }
        UUID schoolId = resolveUserSchoolId(UUID.fromString(uid));
        if (schoolId == null) {
            throw new AccessDeniedException("Tài khoản trường học chưa được gán vào trường nào");
        }
        return schoolId;
    }

    private void assertCanReadQuizForCustomer(Quiz quiz, UUID userSchoolId, User viewer, String quizId) {
        UUID quizSchoolId = resolveQuizSchoolId(quiz);
        if (quizSchoolId != null && !quizSchoolId.equals(userSchoolId)) {
            throw new ResourceNotFoundException("Không tìm thấy quiz: " + quizId);
        }
        if (!canLearnerViewQuizScope(quiz, viewer)) {
            throw new ResourceNotFoundException("Không tìm thấy quiz: " + quizId);
        }
    }

    /** Enforces CLASS_ONLY visibility on quizzes attached to local school contexts. */
    private boolean canLearnerViewQuizScope(Quiz quiz, User viewer) {
        HistoricalContext ctx = quiz != null ? quiz.getHistoricalContext() : null;
        if (ctx == null || ctx.getSchool() == null || ctx.getContentScope() != ContentScope.CLASS_ONLY) {
            return true;
        }
        if (viewer == null) {
            return false;
        }
        if (viewer.getRole() == UserRole.CONTENT_ADMIN
                || viewer.getRole() == UserRole.SYSTEM_ADMIN
                || viewer.getRole() == UserRole.SCHOOL_ADMIN) {
            return true;
        }
        if (viewer.getRole() == UserRole.TEACHER) {
            return ctx.getCreatedBy() != null && viewer.getUid().equals(ctx.getCreatedBy().getUid());
        }
        if (classLocalContentRepository == null || classStudentRepository == null) {
            return true;
        }
        List<UUID> assignedClassIds = classLocalContentRepository
                .findClassIdsByEntityIdAndEntityType(ctx.getContextId(), EntityType.CONTEXT);
        if (assignedClassIds.isEmpty()) {
            return false;
        }
        return classStudentRepository.findActiveClassroomsByStudentUid(viewer.getUid()).stream()
                .anyMatch(c -> assignedClassIds.contains(c.getId()));
    }

    private void assertCanReadQuizForStaff(Quiz quiz, String quizId) {
        if (quiz.getDeletedAt() != null) {
            throw new ResourceNotFoundException("Không tìm thấy quiz: " + quizId);
        }
        String role = SecurityUtils.getRoleName();
        if (isSchoolScopedStaffRole(role) && SecurityUtils.getUserId() != null) {
            UUID userSchoolId = resolveCurrentStaffSchoolId(role);
            UUID quizSchoolId = resolveQuizSchoolId(quiz);
            if (quizSchoolId != null && !quizSchoolId.equals(userSchoolId)) {
                throw new AccessDeniedException("Bạn không có quyền xem bộ đề của trường khác");
            }
        }
    }

    private void assertCanModifyQuiz(Quiz quiz) {
        if (quiz.getDeletedAt() != null) {
            throw new ResourceNotFoundException("Không tìm thấy quiz: " + quiz.getQuizId());
        }
        String role = SecurityUtils.getRoleName();
        if (isSchoolScopedStaffRole(role) && SecurityUtils.getUserId() != null) {
            UUID userSchoolId = resolveCurrentStaffSchoolId(role);
            UUID quizSchoolId = resolveQuizSchoolId(quiz);
            if (quizSchoolId == null) {
                throw new AccessDeniedException("Bạn không có quyền chỉnh sửa hoặc xóa bộ đề Global của hệ thống");
            }
            if (!quizSchoolId.equals(userSchoolId)) {
                throw new AccessDeniedException("Bạn không có quyền chỉnh sửa hoặc xóa bộ đề của trường khác");
            }
        }
    }

    private void assertCanCreateQuizInContext(HistoricalContext context, User user) {
        String role = SecurityUtils.getRoleName();
        UUID contextSchoolId = resolveContextSchoolId(context);
        if (isSchoolScopedStaffRole(role) && SecurityUtils.getUserId() != null) {
            UUID userSchoolId = user.getSchool() != null ? user.getSchool().getId() : null;
            if (userSchoolId == null) {
                throw new AccessDeniedException("Tài khoản trường học chưa được gán vào trường nào");
            }
            if (contextSchoolId == null) {
                throw new AccessDeniedException("Bạn không có quyền tạo bộ đề trong bối cảnh Global của hệ thống");
            }
            if (!contextSchoolId.equals(userSchoolId)) {
                throw new AccessDeniedException("Bạn không có quyền tạo bộ đề cho trường khác");
            }
        }
    }

    private void assertCanMoveQuizToContext(Quiz quiz, HistoricalContext targetContext) {
        UUID currentSchoolId = resolveQuizSchoolId(quiz);
        UUID targetSchoolId = resolveContextSchoolId(targetContext);
        if (currentSchoolId == null && targetSchoolId != null) {
            throw new InvalidRequestException("Không thể chuyển bộ đề Global sang bối cảnh nội bộ của trường");
        }
        if (currentSchoolId != null && !currentSchoolId.equals(targetSchoolId)) {
            throw new AccessDeniedException("Không thể chuyển bộ đề sang bối cảnh của trường khác hoặc Global");
        }
    }

    private EventEra parseEra(String era) {
        if (era == null || era.isBlank()) return null;
        try {
            return EventEra.valueOf(era.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("Giá trị thời đại (era) không hợp lệ: " + era + ". Giá trị hợp lệ: ANCIENT, MEDIEVAL, MODERN, CONTEMPORARY");
        }
    }

    private QuestionDifficulty parseDifficulty(String difficulty) {
        if (difficulty == null || difficulty.isBlank()) return null;
        try {
            return QuestionDifficulty.valueOf(difficulty.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("Giá trị độ khó (difficulty) không hợp lệ: " + difficulty + ". Giá trị hợp lệ: EASY, MEDIUM, HARD");
        }
    }
}
