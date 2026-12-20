package com.historytalk.service.assignment;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.assignment.AntiCheatSummaryResponse;
import com.historytalk.dto.assignment.BattleMapCompareRequest;
import com.historytalk.dto.assignment.BattleMapCompareResponse;
import com.historytalk.dto.assignment.LogAntiCheatEventRequest;
import com.historytalk.dto.assignment.ReadingHeartbeatRequest;
import com.historytalk.dto.assignment.ReadingHeartbeatResponse;
import com.historytalk.dto.assignment.StudentAssignmentResponse;
import com.historytalk.dto.assignment.StudentSubmissionResponse;
import com.historytalk.dto.assignment.SubmitAssignmentRequest;
import com.historytalk.entity.assignment.Assignment;
import com.historytalk.entity.assignment.AssignmentAntiCheatLog;
import com.historytalk.entity.assignment.AssignmentSubmission;
import com.historytalk.entity.chat.ChatSession;
import com.historytalk.entity.chat.Message;
import com.historytalk.entity.enums.AntiCheatEventType;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.ChatSessionMode;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.quiz.Question;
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
import com.historytalk.service.quiz.QuizService;
import com.historytalk.dto.assignment.AssignmentQuizSessionResponse;
import com.historytalk.dto.quiz.QuizStartResponse;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.assignment.AssignmentAntiCheatLogRepository;
import com.historytalk.repository.assignment.AssignmentRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import com.historytalk.security.UserPrincipal;
import com.historytalk.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class StudentAssignmentServiceImpl implements StudentAssignmentService {

    private static final long ANTI_CHEAT_GRACE_MS = 2_000L;
    private static final int MAX_AWAY_DURATION_SECONDS = 86_400;
    private static final int MAX_HEARTBEAT_DELTA_SECONDS = 20;
    private static final int HEARTBEAT_JITTER_BUFFER_SECONDS = 2;
    private static final int DEFAULT_EXAM_QUESTION_COUNT = 5;
    private static final int DEFAULT_VN_MIN_SECONDS = 30;
    private static final int DEFAULT_QUIZ_TIME_LIMIT_SECONDS = 900;
    private static final String QUIZ_TIME_OVER_MESSAGE =
            "Đã hết thời gian làm bài. Hệ thống đã tự động ghi nhận kết quả (0.00 điểm).";
    private static final int MAX_MAP_COMPARE_COUNT = 3;
    private static final double MAP_COMPARE_PENALTY_PER_TRY = 1.0;
    /** Same grace as QuizServiceImpl.submitQuiz: a session is over 60 s after its time limit. */
    private static final int QUIZ_SUBMIT_GRACE_SECONDS = 60;
    private static final ObjectMapper FALLBACK_OBJECT_MAPPER = new ObjectMapper();

    private final AssignmentRepository assignmentRepository;
    private final AssignmentSubmissionRepository assignmentSubmissionRepository;
    private final AssignmentAntiCheatLogRepository assignmentAntiCheatLogRepository;
    private final UserRepository userRepository;
    private final HistoricalContextRepository historicalContextRepository;
    private final CharacterRepository characterRepository;
    private final QuizRepository quizRepository;
    private final QuestionRepository questionRepository;
    private final QuizSessionRepository quizSessionRepository;
    private final QuizService quizService;
    private final MessageRepository messageRepository;
    private final ChatSessionRepository chatSessionRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AssignmentQuizAutoFinalizeHelper quizAutoFinalizeHelper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.repository.classroom.ClassStudentRepository classStudentRepository;

    private void ensureSubmissionMutableAndEnrolled(Assignment assignment, AssignmentSubmission submission, UUID studentUid) {
        if (submission.getStatus() == SubmissionStatus.MISSED) {
            throw new InvalidRequestException("Bài tập đã bị chốt không nộp (0 điểm) do lớp học hoặc năm học đã kết thúc");
        }
        if (submission.getStatus() == SubmissionStatus.EXEMPTED) {
            throw new InvalidRequestException("Bài tập này đã được miễn do bạn đã chuyển lớp hoặc rời khỏi lớp");
        }
        if (classStudentRepository != null && assignment != null && assignment.getClassroom() != null) {
            var enrollmentOpt = classStudentRepository.findByClassroomIdAndStudentUid(
                    assignment.getClassroom().getId(), studentUid);
            if (enrollmentOpt.isEmpty() || !"ACTIVE".equalsIgnoreCase(enrollmentOpt.get().getStatus())) {
                throw new AccessDeniedException("Bạn không còn là học sinh đang theo học của lớp này");
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<StudentAssignmentResponse> getMyAssignments(
            UUID classroomId, SubmissionStatus status, Pageable pageable, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID studentUid = UUID.fromString(userPrincipal.getUid());

        Page<AssignmentSubmission> page = assignmentSubmissionRepository.findStudentSubmissions(
                studentUid, classroomId, status, pageable);

        if (quizAutoFinalizeHelper != null) {
            quizAutoFinalizeHelper.finalizeExpiredInList(page.getContent(), LocalDateTime.now(ZoneOffset.UTC));
        }

        java.util.Map<UUID, String> targetTitles = resolveTargetTitlesBatch(
                page.getContent().stream().map(AssignmentSubmission::getAssignment).toList());

        List<StudentAssignmentResponse> responses = page.getContent().stream()
                .map(s -> mapToStudentAssignmentResponse(s, targetTitles.get(s.getAssignment().getTargetId())))
                .toList();

        return PaginatedResponse.<StudentAssignmentResponse>builder()
                .content(responses)
                .currentPage(page.getNumber() + 1)
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .hasNext(page.hasNext())
                .hasPrevious(page.hasPrevious())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public StudentAssignmentResponse getAssignmentDetail(UUID assignmentId, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID studentUid = UUID.fromString(userPrincipal.getUid());

        AssignmentSubmission submission = assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bài tập hoặc bạn chưa được giao bài tập này"));

        Assignment assignment = submission.getAssignment();
        if (assignment.getDeletedAt() != null || assignment.getStatus() == AssignmentStatus.CANCELLED) {
            throw new ResourceNotFoundException("Bài tập này đã bị hủy hoặc không còn tồn tại");
        }

        if (quizAutoFinalizeHelper != null) {
            quizAutoFinalizeHelper.finalizeExpiredInList(List.of(submission), LocalDateTime.now(ZoneOffset.UTC));
        }

        return mapToStudentAssignmentResponse(submission);
    }

    @Override
    @Transactional
    public StudentSubmissionResponse startAssignment(UUID assignmentId, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID studentUid = UUID.fromString(userPrincipal.getUid());

        AssignmentSubmission submission = assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông tin nộp bài của bạn cho bài tập này"));

        Assignment assignment = submission.getAssignment();
        if (assignment.getDeletedAt() != null || assignment.getStatus() == AssignmentStatus.CANCELLED) {
            throw new InvalidRequestException("Bài tập này hiện không còn khả dụng");
        }
        if (assignment.getStatus() == AssignmentStatus.ARCHIVED) {
            throw new InvalidRequestException("Bài tập này đã đóng, không thể bắt đầu làm bài nữa");
        }

        if (submission.getStatus() == SubmissionStatus.INVALIDATED) {
            throw new InvalidRequestException("Bài làm của bạn đã bị giáo viên hủy do phát hiện gian lận");
        }
        ensureSubmissionMutableAndEnrolled(assignment, submission, studentUid);

        if (submission.getStatus() == SubmissionStatus.NOT_STARTED) {
            submission.setStatus(SubmissionStatus.IN_PROGRESS);
            submission.setStartedAt(LocalDateTime.now(ZoneOffset.UTC));
            assignmentSubmissionRepository.save(submission);
            log.info("Student {} started assignment {}", studentUid, assignmentId);
        }

        return mapToStudentSubmissionResponse(submission);
    }

    @Override
    @Transactional
    public AssignmentQuizSessionResponse openQuizSession(UUID assignmentId, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID studentUid = UUID.fromString(userPrincipal.getUid());

        // Before the row lock below: closing it runs in its own transaction, which would wait for that lock forever.
        if (quizAutoFinalizeHelper != null
                && quizAutoFinalizeHelper.finalizeExpiredSubmission(assignmentId, studentUid, LocalDateTime.now(ZoneOffset.UTC))) {
            throw new InvalidRequestException(QUIZ_TIME_OVER_MESSAGE);
        }

        AssignmentSubmission submission = assignmentSubmissionRepository.findByAssignmentIdAndStudentUidForUpdate(assignmentId, studentUid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông tin nộp bài của bạn cho bài tập này"));
        Assignment assignment = submission.getAssignment();
        if (assignment.getDeletedAt() != null || assignment.getStatus() == AssignmentStatus.CANCELLED) {
            throw new InvalidRequestException("Bài tập này hiện không còn khả dụng");
        }
        if (assignment.getStatus() == AssignmentStatus.ARCHIVED) {
            throw new InvalidRequestException("Bài tập này đã đóng, không thể bắt đầu làm bài nữa");
        }
        if (assignment.getAssignmentType() != AssignmentType.QUIZ_TEST || assignment.getTargetId() == null) {
            throw new InvalidRequestException("Bài tập này không phải bài kiểm tra trắc nghiệm");
        }
        if (submission.getStatus() == SubmissionStatus.INVALIDATED) {
            throw new InvalidRequestException("Bài làm của bạn đã bị giáo viên hủy do phát hiện gian lận");
        }
        ensureSubmissionMutableAndEnrolled(assignment, submission, studentUid);
        if (submission.getStatus() == SubmissionStatus.SUBMITTED || submission.getStatus() == SubmissionStatus.LATE_SUBMITTED) {
            throw new InvalidRequestException("Bạn đã nộp bài tập này rồi");
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        QuizSession session = submission.getQuizSession();
        boolean resumed = session != null;
        QuizStartResponse quiz;
        if (resumed) {
            if (session.getEndTime() != null) {
                throw new InvalidRequestException(
                        "Bạn đã làm xong lượt làm bài của bài tập này. Hãy bấm “Nộp lần làm trước” để nộp bài.");
            }
            if (isQuizSessionOver(session, now)) {
                throw new InvalidRequestException(QUIZ_TIME_OVER_MESSAGE);
            }
            quiz = quizService.resumeQuiz(session.getSessionId(), studentUid);
        } else {
            Integer timeLimit = resolveEffectiveTimeLimit(assignment);
            if (timeLimit == null) {
                timeLimit = DEFAULT_QUIZ_TIME_LIMIT_SECONDS;
            }
            quiz = quizService.startQuiz(assignment.getTargetId().toString(), studentUid, timeLimit);
            session = quizSessionRepository.findBySessionId(UUID.fromString(quiz.getSessionId()))
                    .orElseThrow(() -> new ResourceNotFoundException("Không tạo được phiên làm bài"));
            submission.setQuizSession(session);
            if (submission.getStatus() == SubmissionStatus.NOT_STARTED) {
                submission.setStatus(SubmissionStatus.IN_PROGRESS);
            }
            if (submission.getStartedAt() == null) {
                submission.setStartedAt(now);
            }
            assignmentSubmissionRepository.save(submission);
            log.info("Student {} opened the quiz session {} of assignment {}", studentUid, session.getSessionId(), assignmentId);
        }

        LocalDateTime startedAt = session.getStartTime() != null ? session.getStartTime() : now;
        return AssignmentQuizSessionResponse.builder()
                .sessionId(quiz.getSessionId())
                .quizId(quiz.getQuizId())
                .title(quiz.getTitle())
                .questions(quiz.getQuestions())
                .startedAtMs(startedAt.toInstant(ZoneOffset.UTC).toEpochMilli())
                .limitedTime(session.getLimitedTime())
                .serverTimeMs(now.toInstant(ZoneOffset.UTC).toEpochMilli())
                .resumed(resumed)
                .build();
    }

    /** Past the time limit and its grace: the quiz can no longer be submitted (see QuizServiceImpl.submitQuiz). */
    private static boolean isQuizSessionOver(QuizSession session, LocalDateTime now) {
        return session.getLimitedTime() != null && session.getStartTime() != null
                && !now.isBefore(session.getStartTime().plusSeconds(session.getLimitedTime()).plusSeconds(QUIZ_SUBMIT_GRACE_SECONDS));
    }

    @Override
    @Transactional
    public StudentSubmissionResponse submitAssignment(UUID assignmentId, SubmitAssignmentRequest request, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID studentUid = UUID.fromString(userPrincipal.getUid());

        AssignmentSubmission submission = assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông tin nộp bài của bạn cho bài tập này"));

        Assignment assignment = submission.getAssignment();
        if (assignment.getDeletedAt() != null || assignment.getStatus() == AssignmentStatus.CANCELLED) {
            throw new InvalidRequestException("Bài tập này hiện không còn khả dụng để nộp");
        }
        if (assignment.getStatus() == AssignmentStatus.ARCHIVED) {
            throw new InvalidRequestException("Bài tập này đã đóng, không thể nộp bài nữa");
        }

        if (submission.getStatus() == SubmissionStatus.INVALIDATED) {
            throw new InvalidRequestException("Bài làm của bạn đã bị giáo viên hủy do phát hiện gian lận, không thể nộp lại");
        }
        ensureSubmissionMutableAndEnrolled(assignment, submission, studentUid);
        if (submission.getStatus() == SubmissionStatus.SUBMITTED || submission.getStatus() == SubmissionStatus.LATE_SUBMITTED) {
            throw new InvalidRequestException("Bạn đã nộp bài tập này rồi, không thể nộp lại");
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        SubmissionStatus finalStatus = (assignment.getDeadline() != null && now.isAfter(assignment.getDeadline()))
                ? SubmissionStatus.LATE_SUBMITTED
                : SubmissionStatus.SUBMITTED;

        AssignmentType type = assignment.getAssignmentType();
        int minReq = assignment.getMinRequirement() != null ? assignment.getMinRequirement() : 5;

        switch (type) {
            case AI_CHAT_ROLEPLAY -> handleChatAndExamSubmission(assignment, submission, request, studentUid);
            case QUIZ_TEST -> {
                QuizSession assignedSession = submission.getQuizSession();
                if (assignedSession == null) {
                    throw new InvalidRequestException("Bạn chưa bắt đầu lượt làm bài kiểm tra chính thức cho bài tập này");
                }

                QuizSession quizSession;
                if (request != null && request.getQuizSessionId() != null) {
                    if (!assignedSession.getSessionId().equals(request.getQuizSessionId())) {
                        throw new InvalidRequestException("Phiên làm bài Quiz này không phải lượt làm của bài tập");
                    }
                    quizSession = quizSessionRepository.findBySessionId(request.getQuizSessionId())
                            .orElseThrow(() -> new InvalidRequestException("Phiên làm bài Quiz không tồn tại"));

                    if (quizSession.getUser() == null || !quizSession.getUser().getUid().equals(studentUid)) {
                        throw new AccessDeniedException("Phiên làm bài Quiz không thuộc quyền sở hữu của bạn");
                    }
                    if (quizSession.getQuiz() == null || !quizSession.getQuiz().getQuizId().equals(assignment.getTargetId())) {
                        throw new InvalidRequestException("Phiên làm bài Quiz không khớp với bài quiz được giao trong bài tập");
                    }
                } else {
                    quizSession = assignedSession;
                }

                if (quizSession.getEndTime() == null) {
                    if (isQuizSessionOver(quizSession, now)) {
                        AssignmentQuizAutoFinalizeHelper.applyZeroScoreFinalization(submission);
                        quizSessionRepository.save(quizSession);
                        assignmentSubmissionRepository.save(submission);
                        return mapToStudentSubmissionResponse(submission);
                    }
                    throw new InvalidRequestException("Phiên làm bài Quiz này chưa hoàn thành nộp bài");
                }

                Integer effectiveTimeLimit = assignment.getTimeLimitSeconds() != null
                        ? assignment.getTimeLimitSeconds()
                        : (quizSession.getQuiz() != null && quizSession.getQuiz().getTimeLimitSeconds() != null
                                ? quizSession.getQuiz().getTimeLimitSeconds()
                                : getQuizTimeLimitSafely(assignment.getAssignmentType(), assignment.getTargetId()));
                if (effectiveTimeLimit != null
                        && (quizSession.getLimitedTime() == null
                            || quizSession.getLimitedTime() > effectiveTimeLimit)) {
                    throw new InvalidRequestException(
                            "Phiên làm bài Quiz không tuân thủ giới hạn thời gian của bài tập ("
                                    + Math.max(1, effectiveTimeLimit / 60) + " phút)");
                }

                float correctAnswers = quizSession.getScore() != null ? quizSession.getScore() : 0.0f;
                List<Question> activeQuestions = questionRepository != null
                        ? questionRepository.findActiveByQuizId(quizSession.getQuiz().getQuizId())
                        : Collections.emptyList();
                long totalQuestions = (activeQuestions != null && !activeQuestions.isEmpty())
                        ? activeQuestions.size()
                        : (quizSession.getQuiz().getQuestions() != null
                                ? quizSession.getQuiz().getQuestions().stream()
                                        .filter(q -> q.getDeletedAt() == null)
                                        .count()
                                : 0);
                if (totalQuestions <= 0) {
                    totalQuestions = 1;
                }

                double rawScore = ((double) correctAnswers / totalQuestions) * 10.0;
                BigDecimal score = BigDecimal.valueOf(Math.min(10.0, rawScore)).setScale(2, RoundingMode.HALF_UP);
                submission.setScore(score);
                submission.setQuizSession(quizSession);
            }
            case CONTEXT_READING -> {
                if (submission.getStartedAt() == null) {
                    submission.setStartedAt(now);
                }
                if (request != null && request.getFinalActiveDeltaSeconds() != null && request.getFinalActiveDeltaSeconds() > 0) {
                    applyVerifiedReadingDelta(submission, request.getFinalActiveDeltaSeconds(), now);
                }
                int durationSeconds = submission.getReadingDurationSeconds() != null
                        ? Math.max(0, submission.getReadingDurationSeconds())
                        : 0;
                submission.setReadingDurationSeconds(durationSeconds);

                int readMinReq = resolveReadingMinRequirement(assignment);
                submission.setScore(calculateReadingScore(durationSeconds, readMinReq));
            }
            case BATTLE_MAP_MEMORY -> handleBattleMapMemorySubmission(assignment, submission, request);
            case VISUAL_NOVEL_READING -> handleVisualNovelSubmission(assignment, submission, request, now);
        }

        submission.setStatus(finalStatus);
        submission.setSubmittedAt(now);
        assignmentSubmissionRepository.save(submission);

        log.info("Student {} submitted assignment {}: status={}, score={}",
                studentUid, assignmentId, finalStatus, submission.getScore());

        return mapToStudentSubmissionResponse(submission);
    }

    @Override
    @Transactional
    public AntiCheatSummaryResponse logAntiCheatEvent(
            UUID assignmentId, LogAntiCheatEventRequest request, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID studentUid = UUID.fromString(userPrincipal.getUid());

        AssignmentSubmission submission = assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông tin nộp bài của bạn cho bài tập này"));

        Assignment assignment = submission.getAssignment();
        if (assignment.getDeletedAt() != null || assignment.getStatus() == AssignmentStatus.CANCELLED) {
            throw new InvalidRequestException("Bài tập này hiện không còn khả dụng");
        }

        int currentCount = submission.getTabSwitchCount() != null ? submission.getTabSwitchCount() : 0;
        int currentAway = submission.getTotalAwaySeconds() != null ? submission.getTotalAwaySeconds() : 0;

        // Chỉ ghi nhận khi bài đang làm (IN_PROGRESS) và rời màn hình quá ngưỡng ân hạn 2 giây
        if (submission.getStatus() != SubmissionStatus.IN_PROGRESS
                || assignment.getStatus() == AssignmentStatus.ARCHIVED
                || request == null
                || request.getAwayDurationMs() == null
                || request.getAwayDurationMs() <= ANTI_CHEAT_GRACE_MS
                || request.getLeftAt() == null) {
            return AntiCheatSummaryResponse.builder()
                    .submissionId(submission.getId())
                    .logged(false)
                    .tabSwitchCount(currentCount)
                    .totalAwaySeconds(currentAway)
                    .build();
        }

        LocalDateTime leftAtUtc = LocalDateTime.ofInstant(request.getLeftAt(), ZoneOffset.UTC);
        LocalDateTime returnedAtUtc = request.getReturnedAt() != null
                ? LocalDateTime.ofInstant(request.getReturnedAt(), ZoneOffset.UTC)
                : null;

        // Chống ghi trùng sự kiện nếu cả visibilitychange và pagehide cùng bắn
        if (assignmentAntiCheatLogRepository != null
                && assignmentAntiCheatLogRepository.existsBySubmissionIdAndLeftAt(submission.getId(), leftAtUtc)) {
            return AntiCheatSummaryResponse.builder()
                    .submissionId(submission.getId())
                    .logged(false)
                    .tabSwitchCount(currentCount)
                    .totalAwaySeconds(currentAway)
                    .build();
        }

        int awaySeconds = (int) Math.min(
                MAX_AWAY_DURATION_SECONDS,
                Math.max(2L, Math.round(request.getAwayDurationMs() / 1000.0))
        );

        AntiCheatEventType eventType = request.getEventType() != null
                ? request.getEventType()
                : AntiCheatEventType.TAB_SWITCH;

        AssignmentAntiCheatLog logEntry = AssignmentAntiCheatLog.builder()
                .submission(submission)
                .eventType(eventType)
                .leftAt(leftAtUtc)
                .returnedAt(returnedAtUtc)
                .awayDurationSeconds(awaySeconds)
                .build();
        if (assignmentAntiCheatLogRepository != null) {
            assignmentAntiCheatLogRepository.save(logEntry);
        }

        submission.setTabSwitchCount(currentCount + 1);
        submission.setTotalAwaySeconds(currentAway + awaySeconds);
        assignmentSubmissionRepository.save(submission);

        log.info("Anti-cheat logged for student {} assignment {}: type={}, awaySeconds={}, totalCount={}",
                studentUid, assignmentId, eventType, awaySeconds, submission.getTabSwitchCount());

        return AntiCheatSummaryResponse.builder()
                .submissionId(submission.getId())
                .logged(true)
                .tabSwitchCount(submission.getTabSwitchCount())
                .totalAwaySeconds(submission.getTotalAwaySeconds())
                .build();
    }

    @Override
    @Transactional
    public ReadingHeartbeatResponse recordReadingHeartbeat(
            UUID assignmentId, ReadingHeartbeatRequest request, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID studentUid = UUID.fromString(userPrincipal.getUid());

        AssignmentSubmission submission = assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông tin nộp bài của bạn cho bài tập này"));

        Assignment assignment = submission.getAssignment();
        if (assignment.getDeletedAt() != null || assignment.getStatus() == AssignmentStatus.CANCELLED) {
            throw new InvalidRequestException("Bài tập này hiện không còn khả dụng");
        }
        if (assignment.getStatus() == AssignmentStatus.ARCHIVED) {
            throw new InvalidRequestException("Bài tập này đã đóng, không thể ghi nhận thêm thời gian đọc");
        }
        if (assignment.getAssignmentType() != AssignmentType.CONTEXT_READING
                && assignment.getAssignmentType() != AssignmentType.VISUAL_NOVEL_READING) {
            throw new InvalidRequestException("Chỉ bài tập đọc bối cảnh (CONTEXT_READING) hoặc đọc Visual Novel (VISUAL_NOVEL_READING) mới hỗ trợ ghi nhận nhịp thời gian đọc");
        }
        if (submission.getStatus() == SubmissionStatus.INVALIDATED) {
            throw new InvalidRequestException("Bài làm của bạn đã bị giáo viên hủy do phát hiện gian lận");
        }
        if (submission.getStatus() != SubmissionStatus.IN_PROGRESS) {
            throw new InvalidRequestException("Bài tập chưa ở trạng thái đang làm (IN_PROGRESS)");
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        int requestedDelta = request != null && request.getActiveDeltaSeconds() != null
                ? request.getActiveDeltaSeconds()
                : 0;

        applyVerifiedReadingDelta(submission, requestedDelta, now);
        assignmentSubmissionRepository.save(submission);

        int durationSeconds = submission.getReadingDurationSeconds() != null ? submission.getReadingDurationSeconds() : 0;
        int minReq = resolveReadingMinRequirement(assignment);

        return ReadingHeartbeatResponse.builder()
                .readingDurationSeconds(durationSeconds)
                .minRequirement(minReq)
                .estimatedScore(calculateReadingScore(durationSeconds, minReq))
                .build();
    }

    @Override
    @Transactional
    public BattleMapCompareResponse compareBattleMap(
            UUID assignmentId, BattleMapCompareRequest request, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID studentUid = UUID.fromString(userPrincipal.getUid());

        AssignmentSubmission submission = assignmentSubmissionRepository.findByAssignmentIdAndStudentUidForUpdate(assignmentId, studentUid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông tin nộp bài của bạn cho bài tập này"));

        Assignment assignment = submission.getAssignment();
        if (assignment.getDeletedAt() != null || assignment.getStatus() == AssignmentStatus.CANCELLED) {
            throw new InvalidRequestException("Bài tập này hiện không còn khả dụng");
        }
        if (assignment.getStatus() == AssignmentStatus.ARCHIVED) {
            throw new InvalidRequestException("Bài tập này đã đóng, không thể so sánh thêm");
        }
        if (assignment.getAssignmentType() != AssignmentType.BATTLE_MAP_MEMORY) {
            throw new InvalidRequestException("Chỉ bài tập thử thách trí nhớ bản đồ mới hỗ trợ so sánh thử");
        }
        if (submission.getStatus() == SubmissionStatus.INVALIDATED) {
            throw new InvalidRequestException("Bài làm của bạn đã bị giáo viên hủy do phát hiện gian lận");
        }
        ensureSubmissionMutableAndEnrolled(assignment, submission, studentUid);
        if (submission.getStatus() == SubmissionStatus.SUBMITTED || submission.getStatus() == SubmissionStatus.LATE_SUBMITTED) {
            throw new InvalidRequestException("Bạn đã nộp bài tập này rồi");
        }

        int currentCompare = submission.getMapCompareCount() != null ? submission.getMapCompareCount() : 0;
        if (currentCompare >= MAX_MAP_COMPARE_COUNT) {
            throw new InvalidRequestException(
                    "Bạn đã dùng hết " + MAX_MAP_COMPARE_COUNT + " lần so sánh thử. Hãy hoàn thiện bài vẽ và bấm Nộp bài.");
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (submission.getStatus() == SubmissionStatus.NOT_STARTED) {
            submission.setStatus(SubmissionStatus.IN_PROGRESS);
        }
        if (submission.getStartedAt() == null) {
            submission.setStartedAt(now);
        }

        HistoricalContext context = historicalContextRepository.findById(assignment.getTargetId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử của bài tập"));

        Object attemptRaw = request != null ? request.getBattleMapAttempt() : null;
        Double aspect = request != null ? request.getBattleMapAspect() : null;

        BattleMapScorer.BattleMapScoreResult result = BattleMapScorer.score(
                context.getBattleMap(), attemptRaw, aspect, FALLBACK_OBJECT_MAPPER);

        int nextCompareCount = currentCompare + 1;
        submission.setMapCompareCount(nextCompareCount);
        assignmentSubmissionRepository.save(submission);

        BigDecimal estimatedScore = calculateBattleMapFinalScore(result.percent(), assignment.getMinRequirement(), nextCompareCount);
        log.info("Student {} preview-compared battle map for assignment {}: compareCount={}/{}, accuracy={}%, estimatedScore={}",
                studentUid, assignmentId, nextCompareCount, MAX_MAP_COMPARE_COUNT, result.percent(), estimatedScore);

        return BattleMapCompareResponse.builder()
                .mapAccuracyPercent(BigDecimal.valueOf(result.percent()).setScale(2, RoundingMode.HALF_UP))
                .mapResult(result)
                .mapCompareCount(nextCompareCount)
                .maxCompareCount(MAX_MAP_COMPARE_COUNT)
                .penaltyPerCompare(BigDecimal.valueOf(MAP_COMPARE_PENALTY_PER_TRY).setScale(2, RoundingMode.HALF_UP))
                .estimatedScore(estimatedScore)
                .build();
    }

    private void applyVerifiedReadingDelta(AssignmentSubmission submission, int requestedDeltaSeconds, LocalDateTime now) {
        if (submission.getStartedAt() == null) {
            submission.setStartedAt(now);
        }
        int current = submission.getReadingDurationSeconds() != null ? Math.max(0, submission.getReadingDurationSeconds()) : 0;
        if (requestedDeltaSeconds <= 0) {
            submission.setLastReadingHeartbeatAt(now);
            return;
        }

        int clampedRequest = Math.min(requestedDeltaSeconds, MAX_HEARTBEAT_DELTA_SECONDS);
        LocalDateTime anchor = submission.getLastReadingHeartbeatAt() != null
                ? submission.getLastReadingHeartbeatAt()
                : submission.getStartedAt();
        long realWindowSeconds = Math.max(0L, Duration.between(anchor, now).getSeconds());
        int maxAllowedByWindow = (int) Math.min(MAX_HEARTBEAT_DELTA_SECONDS, realWindowSeconds + HEARTBEAT_JITTER_BUFFER_SECONDS);
        int acceptedDelta = Math.max(0, Math.min(clampedRequest, maxAllowedByWindow));

        long wallClockCap = Math.max(0L, Duration.between(submission.getStartedAt(), now).getSeconds()) + HEARTBEAT_JITTER_BUFFER_SECONDS;
        int updatedTotal = (int) Math.min(wallClockCap, (long) current + acceptedDelta);

        submission.setReadingDurationSeconds(Math.max(current, updatedTotal));
        submission.setLastReadingHeartbeatAt(now);
    }

    private int resolveReadingMinRequirement(Assignment assignment) {
        if (assignment.getMinRequirement() != null && assignment.getMinRequirement() > 0) {
            return assignment.getMinRequirement();
        }
        return assignment.getAssignmentType() == AssignmentType.VISUAL_NOVEL_READING
                ? DEFAULT_VN_MIN_SECONDS
                : 60;
    }

    private BigDecimal calculateReadingScore(int durationSeconds, int minRequirement) {
        double rawScore = ((double) Math.max(0, durationSeconds) / Math.max(1, minRequirement)) * 10.0;
        return BigDecimal.valueOf(Math.min(10.0, rawScore)).setScale(2, RoundingMode.HALF_UP);
    }

    private StudentAssignmentResponse mapToStudentAssignmentResponse(AssignmentSubmission s) {
        Assignment a = s.getAssignment();
        return mapToStudentAssignmentResponse(s, getTargetTitleSafely(a.getAssignmentType(), a.getTargetId()));
    }

    private StudentAssignmentResponse mapToStudentAssignmentResponse(AssignmentSubmission s, String resolvedTargetTitle) {
        Assignment a = s.getAssignment();
        boolean isExpired = a.getDeadline() != null && LocalDateTime.now(ZoneOffset.UTC).isAfter(a.getDeadline());

        return StudentAssignmentResponse.builder()
                .assignmentId(a.getId())
                .classroomId(a.getClassroom().getId())
                .className(a.getClassroom().getClassName())
                .title(a.getTitle())
                .description(a.getDescription())
                .assignmentType(a.getAssignmentType())
                .targetId(a.getTargetId())
                .targetTitle(resolvedTargetTitle)
                .deadline(a.getDeadline())
                .minRequirement(a.getMinRequirement())
                .examQuestionCount(a.getExamQuestionCount())
                .timeLimitSeconds(resolveEffectiveTimeLimit(a))
                .submissionStatus(s.getStatus())
                .score(s.getScore())
                .messageCount(s.getMessageCount())
                .readingDurationSeconds(s.getReadingDurationSeconds())
                .startedAt(s.getStartedAt())
                .submittedAt(s.getSubmittedAt())
                .isExpired(isExpired)
                .tabSwitchCount(s.getTabSwitchCount() != null ? s.getTabSwitchCount() : 0)
                .totalAwaySeconds(s.getTotalAwaySeconds() != null ? s.getTotalAwaySeconds() : 0)
                .invalidatedAt(s.getInvalidatedAt())
                .invalidationReason(s.getInvalidationReason())
                .quizSessionId(s.getQuizSession() != null ? s.getQuizSession().getSessionId() : null)
                .chatSessionId(s.getChatSessionId())
                .examSessionId(s.getExamSessionId())
                .examScore(s.getExamScore())
                .examCorrectCount(s.getExamCorrectCount())
                .examPartialCount(s.getExamPartialCount())
                .examIncorrectCount(s.getExamIncorrectCount())
                .examTotalQuestions(s.getExamTotalQuestions())
                .mapAccuracyPercent(s.getMapAccuracyPercent())
                .mapCompareCount(s.getMapCompareCount() != null ? s.getMapCompareCount() : 0)
                .mapAttempt(deserializeJsonSafely(s.getMapAttemptJson()))
                .mapResult(deserializeJsonSafely(s.getMapResultJson()))
                .vnCompletedNodesCount(s.getVnCompletedNodesCount())
                .vnQuizCorrectCount(s.getVnQuizCorrectCount())
                .vnQuizTotalCount(s.getVnQuizTotalCount())
                .vnEndNodeId(s.getVnEndNodeId())
                .build();
    }

    private java.util.Map<UUID, String> resolveTargetTitlesBatch(List<Assignment> assignments) {
        java.util.Map<UUID, String> result = new java.util.HashMap<>();
        if (assignments == null || assignments.isEmpty()) {
            return result;
        }
        try {
            List<UUID> contextIds = assignments.stream()
                    .filter(a -> isContextBasedType(a.getAssignmentType()) && a.getTargetId() != null)
                    .map(Assignment::getTargetId).distinct().toList();
            if (!contextIds.isEmpty()) {
                historicalContextRepository.findAllById(contextIds)
                        .forEach(hc -> result.put(hc.getContextId(), hc.getName()));
            }
            List<UUID> charIds = assignments.stream()
                    .filter(a -> a.getAssignmentType() == AssignmentType.AI_CHAT_ROLEPLAY && a.getTargetId() != null)
                    .map(Assignment::getTargetId).distinct().toList();
            if (!charIds.isEmpty()) {
                characterRepository.findAllById(charIds)
                        .forEach(c -> result.put(c.getCharacterId(), c.getName()));
            }
            List<UUID> quizIds = assignments.stream()
                    .filter(a -> a.getAssignmentType() == AssignmentType.QUIZ_TEST && a.getTargetId() != null)
                    .map(Assignment::getTargetId).distinct().toList();
            if (!quizIds.isEmpty()) {
                quizRepository.findAllById(quizIds)
                        .forEach(q -> result.put(q.getQuizId(), q.getTitle()));
            }
        } catch (Exception e) {
            log.warn("Could not batch load target titles: {}", e.getMessage());
        }
        return result;
    }

    private StudentSubmissionResponse mapToStudentSubmissionResponse(AssignmentSubmission s) {
        return StudentSubmissionResponse.builder()
                .submissionId(s.getId())
                .assignmentId(s.getAssignment().getId())
                .status(s.getStatus())
                .score(s.getScore())
                .messageCount(s.getMessageCount())
                .readingDurationSeconds(s.getReadingDurationSeconds())
                .startedAt(s.getStartedAt())
                .submittedAt(s.getSubmittedAt())
                .tabSwitchCount(s.getTabSwitchCount() != null ? s.getTabSwitchCount() : 0)
                .totalAwaySeconds(s.getTotalAwaySeconds() != null ? s.getTotalAwaySeconds() : 0)
                .invalidatedAt(s.getInvalidatedAt())
                .invalidationReason(s.getInvalidationReason())
                .quizSessionId(s.getQuizSession() != null ? s.getQuizSession().getSessionId() : null)
                .chatSessionId(s.getChatSessionId())
                .examSessionId(s.getExamSessionId())
                .examScore(s.getExamScore())
                .examCorrectCount(s.getExamCorrectCount())
                .examPartialCount(s.getExamPartialCount())
                .examIncorrectCount(s.getExamIncorrectCount())
                .examTotalQuestions(s.getExamTotalQuestions())
                .mapAccuracyPercent(s.getMapAccuracyPercent())
                .mapCompareCount(s.getMapCompareCount() != null ? s.getMapCompareCount() : 0)
                .mapAttempt(deserializeJsonSafely(s.getMapAttemptJson()))
                .mapResult(deserializeJsonSafely(s.getMapResultJson()))
                .vnCompletedNodesCount(s.getVnCompletedNodesCount())
                .vnQuizCorrectCount(s.getVnQuizCorrectCount())
                .vnQuizTotalCount(s.getVnQuizTotalCount())
                .vnEndNodeId(s.getVnEndNodeId())
                .build();
    }

    private Integer resolveEffectiveTimeLimit(Assignment assignment) {
        if (assignment.getAssignmentType() != AssignmentType.QUIZ_TEST) {
            return null;
        }
        if (assignment.getTimeLimitSeconds() != null) {
            return assignment.getTimeLimitSeconds();
        }
        return getQuizTimeLimitSafely(assignment.getAssignmentType(), assignment.getTargetId());
    }

    private Integer getQuizTimeLimitSafely(AssignmentType type, UUID targetId) {
        if (type != AssignmentType.QUIZ_TEST || targetId == null || quizRepository == null) {
            return null;
        }
        try {
            return quizRepository.findById(targetId)
                    .map(com.historytalk.entity.quiz.Quiz::getTimeLimitSeconds)
                    .orElse(null);
        } catch (Exception e) {
            log.warn("Could not resolve quiz timeLimitSeconds for targetId={}: {}", targetId, e.getMessage());
            return null;
        }
    }

    private String getTargetTitleSafely(AssignmentType type, UUID targetId) {
        if (type == null || targetId == null) {
            return null;
        }
        try {
            return switch (type) {
                case CONTEXT_READING, BATTLE_MAP_MEMORY, VISUAL_NOVEL_READING -> historicalContextRepository.findById(targetId)
                        .map(hc -> hc.getName())
                        .orElse(null);
                case AI_CHAT_ROLEPLAY -> characterRepository.findById(targetId)
                        .map(c -> c.getName())
                        .orElse(null);
                case QUIZ_TEST -> quizRepository.findById(targetId)
                        .map(q -> q.getTitle())
                        .orElse(null);
            };
        } catch (Exception e) {
            log.warn("Could not load target title for type={} id={}: {}", type, targetId, e.getMessage());
            return null;
        }
    }

    /**
     * Business Rules for 2-Step AI_CHAT_ROLEPLAY:
     * Step 1: Chat with target character (mode = CHAT) reaching >= minRequirement AI turns BEFORE Step 2 starts.
     * Step 2: Oral Exam (mode = EXAM) launched from Step 1 (sourceSessionId == chatSession.sessionId),
     *         having >= assignment.examQuestionCount questions, and completed (answered == total).
     * Anti-cheat: Neither chatSessionId nor examSessionId may be reused across assignments.
     * Scoring: 30% Step-1 Chat + 70% Step-2 Oral Exam (0.00 - 10.00), with Step 1 acting as mandatory gatekeeper.
     */
    private void handleChatAndExamSubmission(
            Assignment assignment,
            AssignmentSubmission submission,
            SubmitAssignmentRequest request,
            UUID studentUid) {
        List<SubmissionStatus> usedStatuses = List.of(
                SubmissionStatus.SUBMITTED, SubmissionStatus.LATE_SUBMITTED, SubmissionStatus.INVALIDATED);
        int requiredChatTurns = assignment.getMinRequirement() != null && assignment.getMinRequirement() > 0
                ? assignment.getMinRequirement()
                : 5;
        int requiredExamQuestions = assignment.getExamQuestionCount() != null && assignment.getExamQuestionCount() > 0
                ? assignment.getExamQuestionCount()
                : DEFAULT_EXAM_QUESTION_COUNT;

        ChatSession examSession = resolveExamSession(assignment, request, studentUid, usedStatuses);

        // Verify Step 2 exam session constraints
        if (examSession.getMode() != ChatSessionMode.EXAM) {
            throw new InvalidRequestException("Phiên nộp bài Bước 2 phải là phiên vấn đáp (mode = EXAM)");
        }
        if (examSession.getCharacter() == null
                || !examSession.getCharacter().getCharacterId().equals(assignment.getTargetId())) {
            throw new InvalidRequestException("Phiên vấn đáp không phải với nhân vật lịch sử được yêu cầu trong bài tập");
        }
        if (examSession.getSourceSessionId() == null) {
            throw new InvalidRequestException(
                    "Bạn phải hoàn thành Bước 1 (Chat với nhân vật) rồi khởi tạo Bước 2 (Vấn đáp) từ chính cuộc trò chuyện đó");
        }
        if (request != null && request.getChatSessionId() != null
                && !request.getChatSessionId().equals(examSession.getSourceSessionId())) {
            throw new InvalidRequestException("Phiên vấn đáp Bước 2 không xuất phát từ phiên trò chuyện Bước 1 đã chọn");
        }
        if (assignmentSubmissionRepository.existsByExamSessionIdAndStatusIn(examSession.getSessionId(), usedStatuses)) {
            throw new InvalidRequestException("Phiên vấn đáp này đã được sử dụng để nộp cho một bài tập khác");
        }

        // Resolve & verify Step 1 chat session linked via sourceSessionId
        ChatSession chatSession = chatSessionRepository
                .findActiveBySessionIdAndUserUid(examSession.getSourceSessionId(), studentUid)
                .orElseThrow(() -> new InvalidRequestException(
                        "Không tìm thấy phiên trò chuyện Bước 1 liên kết với buổi vấn đáp"));
        if (chatSession.getMode() != ChatSessionMode.CHAT) {
            throw new InvalidRequestException("Phiên nguồn Bước 1 phải là phiên trò chuyện (mode = CHAT)");
        }
        if (chatSession.getCharacter() == null
                || !chatSession.getCharacter().getCharacterId().equals(assignment.getTargetId())) {
            throw new InvalidRequestException("Phiên chat Bước 1 không phải với nhân vật lịch sử được yêu cầu trong bài tập");
        }
        if (assignmentSubmissionRepository.existsByChatSessionIdAndStatusIn(chatSession.getSessionId(), usedStatuses)) {
            throw new InvalidRequestException("Phiên trò chuyện Bước 1 này đã được sử dụng để nộp cho một bài tập khác");
        }

        // BR-02: Step 1 must reach minRequirement AI turns BEFORE Step 2 exam started
        long chatTurnsBeforeExam = examSession.getCreatedAt() != null
                ? messageRepository.countAiMessagesInSessionBefore(chatSession.getSessionId(), examSession.getCreatedAt())
                : messageRepository.countAiMessagesInSession(chatSession.getSessionId());
        if (chatTurnsBeforeExam < requiredChatTurns) {
            throw new InvalidRequestException(
                    "Bước 1 chưa đạt yêu cầu: bạn cần hoàn thành tối thiểu " + requiredChatTurns
                            + " lượt hỏi–đáp với nhân vật trước khi chuyển sang Bước 2 (hiện có "
                            + chatTurnsBeforeExam + " lượt)");
        }

        // BR-03: Step 2 exam must meet required question count and be fully answered
        int totalQuestions = examSession.getExamQuestionCount() != null ? examSession.getExamQuestionCount() : 0;
        if (totalQuestions < requiredExamQuestions) {
            throw new InvalidRequestException(
                    "Buổi vấn đáp Bước 2 phải có tối thiểu " + requiredExamQuestions
                            + " câu hỏi theo yêu cầu bài tập (hiện có " + totalQuestions + " câu)");
        }

        List<Message> examMessages = messageRepository
                .findByChatSessionSessionIdOrderByTimestampAsc(examSession.getSessionId(), false);
        ExamVerdictSummary verdictSummary = summarizeExamVerdicts(examMessages, totalQuestions);
        if (!verdictSummary.finished()) {
            throw new InvalidRequestException(
                    "Bạn chưa hoàn thành tất cả câu hỏi trong buổi vấn đáp Bước 2 ("
                            + verdictSummary.answered() + "/" + totalQuestions + " câu)");
        }

        BigDecimal examScore = verdictSummary.score();
        double chatScore = Math.min(10.0, ((double) chatTurnsBeforeExam / Math.max(1, requiredChatTurns)) * 10.0);
        double combinedScore = Math.min(10.0, 0.3 * chatScore + 0.7 * examScore.doubleValue());
        BigDecimal finalScore = BigDecimal.valueOf(combinedScore).setScale(2, RoundingMode.HALF_UP);

        submission.setChatSessionId(chatSession.getSessionId());
        submission.setMessageCount((int) chatTurnsBeforeExam);
        submission.setExamSessionId(examSession.getSessionId());
        submission.setExamScore(examScore);
        submission.setExamCorrectCount(verdictSummary.correct());
        submission.setExamPartialCount(verdictSummary.partial());
        submission.setExamIncorrectCount(verdictSummary.incorrect());
        submission.setExamTotalQuestions(totalQuestions);
        submission.setScore(finalScore);
    }

    private ChatSession resolveExamSession(
            Assignment assignment,
            SubmitAssignmentRequest request,
            UUID studentUid,
            List<SubmissionStatus> usedStatuses) {
        if (request != null && request.getExamSessionId() != null) {
            return chatSessionRepository.findActiveBySessionIdAndUserUid(request.getExamSessionId(), studentUid)
                    .orElseThrow(() -> new InvalidRequestException(
                            "Phiên vấn đáp không tồn tại hoặc không thuộc quyền sở hữu của bạn"));
        }

        List<ChatSession> examSessions = chatSessionRepository.findByUserAndCharacterAndMode(
                studentUid, assignment.getTargetId(), ChatSessionMode.EXAM);

        UUID requestedChatId = request != null ? request.getChatSessionId() : null;
        if (requestedChatId != null) {
            // Verify the requested chat session exists & belongs to student first for clear error feedback
            ChatSession chat = chatSessionRepository.findActiveBySessionIdAndUserUid(requestedChatId, studentUid)
                    .orElseThrow(() -> new InvalidRequestException(
                            "Phiên chat không tồn tại hoặc không thuộc quyền sở hữu của bạn"));
            if (chat.getCharacter() != null && !chat.getCharacter().getCharacterId().equals(assignment.getTargetId())) {
                throw new InvalidRequestException("Phiên chat không phải với nhân vật lịch sử được yêu cầu trong bài tập");
            }
            return examSessions.stream()
                    .filter(es -> requestedChatId.equals(es.getSourceSessionId()))
                    .filter(es -> !assignmentSubmissionRepository.existsByExamSessionIdAndStatusIn(es.getSessionId(), usedStatuses))
                    .findFirst()
                    .orElseThrow(() -> new InvalidRequestException(
                            "Bạn cần hoàn thành Bước 2 (Vấn đáp từ cuộc trò chuyện Bước 1) trước khi nộp bài"));
        }

        // Auto-resolution: prefer unused linked EXAM sessions that are already finished
        List<ChatSession> candidates = examSessions.stream()
                .filter(es -> es.getSourceSessionId() != null)
                .filter(es -> !assignmentSubmissionRepository.existsByExamSessionIdAndStatusIn(es.getSessionId(), usedStatuses))
                .filter(es -> !assignmentSubmissionRepository.existsByChatSessionIdAndStatusIn(es.getSourceSessionId(), usedStatuses))
                .toList();

        if (candidates.isEmpty()) {
            throw new InvalidRequestException(
                    "Bạn cần hoàn thành Bước 1 (trò chuyện với nhân vật) rồi thực hiện Bước 2 (Vấn đáp từ cuộc trò chuyện đó) trước khi nộp bài");
        }

        for (ChatSession candidate : candidates) {
            int total = candidate.getExamQuestionCount() != null ? candidate.getExamQuestionCount() : 0;
            List<Message> msgs = messageRepository.findByChatSessionSessionIdOrderByTimestampAsc(candidate.getSessionId(), false);
            if (summarizeExamVerdicts(msgs, total).finished()) {
                return candidate;
            }
        }
        return candidates.get(0);
    }

    private record ExamVerdictSummary(int correct, int partial, int incorrect, int answered, boolean finished, BigDecimal score) {
    }

    private ExamVerdictSummary summarizeExamVerdicts(List<Message> messages, int totalQuestions) {
        int correct = 0;
        int partial = 0;
        int incorrect = 0;
        if (messages != null) {
            for (Message msg : messages) {
                if (msg.getExamVerdict() == null) {
                    continue;
                }
                switch (msg.getExamVerdict()) {
                    case CORRECT -> correct++;
                    case PARTIAL -> partial++;
                    case INCORRECT -> incorrect++;
                }
            }
        }
        int answered = correct + partial + incorrect;
        boolean finished = totalQuestions > 0 && answered >= totalQuestions;
        double rawScore = totalQuestions > 0
                ? Math.round((correct + partial * 0.5) * 100.0 / totalQuestions) / 10.0
                : 0.0;
        BigDecimal score = BigDecimal.valueOf(Math.min(10.0, rawScore)).setScale(2, RoundingMode.HALF_UP);
        return new ExamVerdictSummary(correct, partial, incorrect, answered, finished, score);
    }

    private void handleBattleMapMemorySubmission(
            Assignment assignment,
            AssignmentSubmission submission,
            SubmitAssignmentRequest request) {
        if (submission.getStartedAt() == null) {
            throw new InvalidRequestException("Vui lòng bắt đầu làm bài tập thử thách trí nhớ bản đồ trước khi nộp bài");
        }
        HistoricalContext context = historicalContextRepository.findById(assignment.getTargetId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử của bài tập"));

        Object attemptRaw = request != null ? request.getBattleMapAttempt() : null;
        Double aspect = request != null ? request.getBattleMapAspect() : null;

        BattleMapScorer.BattleMapScoreResult result = BattleMapScorer.score(
                context.getBattleMap(), attemptRaw, aspect, FALLBACK_OBJECT_MAPPER);

        int compareCount = submission.getMapCompareCount() != null ? Math.max(0, submission.getMapCompareCount()) : 0;
        BigDecimal score = calculateBattleMapFinalScore(result.percent(), assignment.getMinRequirement(), compareCount);

        submission.setScore(score);
        submission.setMapAccuracyPercent(BigDecimal.valueOf(result.percent()).setScale(2, RoundingMode.HALF_UP));
        submission.setMapAttemptJson(serializeJsonSafely(attemptRaw));
        submission.setMapResultJson(serializeJsonSafely(result));
    }

    private BigDecimal calculateBattleMapFinalScore(double accuracyPercent, Integer minRequirement, int compareCount) {
        int targetPercent = minRequirement != null && minRequirement > 0
                ? Math.min(100, minRequirement)
                : 100;
        double baseScore = Math.min(10.0, (accuracyPercent / targetPercent) * 10.0);
        double penalty = Math.min(MAX_MAP_COMPARE_COUNT, Math.max(0, compareCount)) * MAP_COMPARE_PENALTY_PER_TRY;
        double finalScore = Math.max(0.0, baseScore - penalty);
        return BigDecimal.valueOf(finalScore).setScale(2, RoundingMode.HALF_UP);
    }

    private void handleVisualNovelSubmission(
            Assignment assignment,
            AssignmentSubmission submission,
            SubmitAssignmentRequest request,
            LocalDateTime now) {
        if (submission.getStartedAt() == null) {
            submission.setStartedAt(now);
        }
        if (request != null && request.getFinalActiveDeltaSeconds() != null && request.getFinalActiveDeltaSeconds() > 0) {
            applyVerifiedReadingDelta(submission, request.getFinalActiveDeltaSeconds(), now);
        }

        HistoricalContext context = historicalContextRepository.findById(assignment.getTargetId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử của bài tập"));

        StoryScriptGrader.StoryGradeResult vnResult = StoryScriptGrader.verifyAndGrade(
                context.getStoryScript(),
                request != null ? request.getVisitedNodeIds() : null,
                request != null ? request.getStoryQuizAnswers() : null,
                FALLBACK_OBJECT_MAPPER);

        int durationSeconds = submission.getReadingDurationSeconds() != null
                ? Math.max(0, submission.getReadingDurationSeconds())
                : 0;
        submission.setReadingDurationSeconds(durationSeconds);

        double rawScore = vnResult.quizTotalCount() > 0
                ? ((double) vnResult.quizCorrectCount() / vnResult.quizTotalCount()) * 10.0
                : 10.0;

        submission.setScore(BigDecimal.valueOf(Math.min(10.0, rawScore)).setScale(2, RoundingMode.HALF_UP));
        submission.setVnCompletedNodesCount(vnResult.completedNodesCount());
        submission.setVnQuizCorrectCount(vnResult.quizCorrectCount());
        submission.setVnQuizTotalCount(vnResult.quizTotalCount());
        submission.setVnEndNodeId(vnResult.endNodeId());
    }

    private boolean isContextBasedType(AssignmentType type) {
        return type == AssignmentType.CONTEXT_READING
                || type == AssignmentType.BATTLE_MAP_MEMORY
                || type == AssignmentType.VISUAL_NOVEL_READING;
    }

    private String serializeJsonSafely(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String s) {
            return s;
        }
        try {
            return FALLBACK_OBJECT_MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            log.warn("Could not serialize assignment JSON payload: {}", e.getMessage());
            return null;
        }
    }

    private Object deserializeJsonSafely(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return FALLBACK_OBJECT_MAPPER.readValue(json, new TypeReference<Object>() {});
        } catch (Exception e) {
            log.warn("Could not deserialize assignment JSON payload: {}", e.getMessage());
            return null;
        }
    }

    private UserPrincipal resolvePrincipal(UserPrincipal principal) {
        if (principal != null) {
            return principal;
        }
        String userId = SecurityUtils.getUserId();
        if (userId == null) {
            throw new AccessDeniedException("Chưa xác thực hoặc token không hợp lệ");
        }
        User user = userRepository.findById(UUID.fromString(userId))
                .orElseThrow(() -> new AccessDeniedException("Không tìm thấy thông tin tài khoản người dùng"));
        return new UserPrincipal(user);
    }
}
