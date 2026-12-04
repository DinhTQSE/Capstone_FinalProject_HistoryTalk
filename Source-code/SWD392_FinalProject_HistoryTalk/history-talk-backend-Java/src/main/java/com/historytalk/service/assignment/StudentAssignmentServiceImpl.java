package com.historytalk.service.assignment;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.assignment.AntiCheatSummaryResponse;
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
import com.historytalk.entity.enums.AntiCheatEventType;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.SubmissionStatus;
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

    private final AssignmentRepository assignmentRepository;
    private final AssignmentSubmissionRepository assignmentSubmissionRepository;
    private final AssignmentAntiCheatLogRepository assignmentAntiCheatLogRepository;
    private final UserRepository userRepository;
    private final HistoricalContextRepository historicalContextRepository;
    private final CharacterRepository characterRepository;
    private final QuizRepository quizRepository;
    private final QuestionRepository questionRepository;
    private final QuizSessionRepository quizSessionRepository;
    private final MessageRepository messageRepository;
    private final ChatSessionRepository chatSessionRepository;

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<StudentAssignmentResponse> getMyAssignments(
            UUID classroomId, SubmissionStatus status, Pageable pageable, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID studentUid = UUID.fromString(userPrincipal.getUid());

        Page<AssignmentSubmission> page = assignmentSubmissionRepository.findStudentSubmissions(
                studentUid, classroomId, status, pageable);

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
            case AI_CHAT_ROLEPLAY -> {
                List<SubmissionStatus> submittedStatuses = List.of(SubmissionStatus.SUBMITTED, SubmissionStatus.LATE_SUBMITTED);
                ChatSession chatSession;
                if (request != null && request.getChatSessionId() != null) {
                    chatSession = chatSessionRepository.findActiveBySessionIdAndUserUid(request.getChatSessionId(), studentUid)
                            .orElseThrow(() -> new InvalidRequestException("Phiên chat không tồn tại hoặc không thuộc quyền sở hữu của bạn"));

                    if (chatSession.getCharacter() != null && !chatSession.getCharacter().getCharacterId().equals(assignment.getTargetId())) {
                        throw new InvalidRequestException("Phiên chat không phải với nhân vật lịch sử được yêu cầu trong bài tập");
                    }

                    if (assignmentSubmissionRepository.existsByChatSessionIdAndStatusIn(chatSession.getSessionId(), submittedStatuses)) {
                        throw new InvalidRequestException("Phiên trò chuyện này đã được sử dụng để nộp cho một bài tập khác");
                    }
                } else {
                    List<ChatSession> sessions = chatSessionRepository.findByUserAndCharacter(studentUid, assignment.getTargetId()).stream()
                            .filter(cs -> !assignmentSubmissionRepository.existsByChatSessionIdAndStatusIn(cs.getSessionId(), submittedStatuses))
                            .toList();
                    if (sessions.isEmpty()) {
                        throw new InvalidRequestException("Bạn chưa có phiên trò chuyện nào với nhân vật lịch sử được yêu cầu trong bài tập");
                    }
                    chatSession = sessions.get(0);
                }

                long aiMsgCount = messageRepository.countAiMessagesInSession(chatSession.getSessionId());
                if (aiMsgCount <= 0) {
                    throw new InvalidRequestException("Bạn cần đặt ít nhất 1 câu hỏi và nhận phản hồi từ nhân vật trước khi nộp bài");
                }
                int msgCount = (int) aiMsgCount;
                submission.setMessageCount(msgCount);
                submission.setChatSessionId(chatSession.getSessionId());

                double rawScore = minReq <= 0 ? 10.0 : ((double) msgCount / minReq) * 10.0;
                BigDecimal score = BigDecimal.valueOf(Math.min(10.0, rawScore)).setScale(2, RoundingMode.HALF_UP);
                submission.setScore(score);
            }
            case QUIZ_TEST -> {
                QuizSession quizSession;
                if (request != null && request.getQuizSessionId() != null) {
                    quizSession = quizSessionRepository.findBySessionId(request.getQuizSessionId())
                            .orElseThrow(() -> new InvalidRequestException("Phiên làm bài Quiz không tồn tại"));

                    if (quizSession.getUser() == null || !quizSession.getUser().getUid().equals(studentUid)) {
                        throw new AccessDeniedException("Phiên làm bài Quiz không thuộc quyền sở hữu của bạn");
                    }

                    if (quizSession.getQuiz() == null || !quizSession.getQuiz().getQuizId().equals(assignment.getTargetId())) {
                        throw new InvalidRequestException("Phiên làm bài Quiz không khớp với bài quiz được giao trong bài tập");
                    }

                    if (quizSession.getEndTime() == null) {
                        throw new InvalidRequestException("Phiên làm bài Quiz này chưa hoàn thành nộp bài");
                    }
                } else {
                    List<QuizSession> completedSessions = quizSessionRepository.findCompletedByQuizAndUser(assignment.getTargetId(), studentUid);
                    if (completedSessions.isEmpty()) {
                        throw new InvalidRequestException("Bạn chưa hoàn thành bài làm trắc nghiệm nào cho bộ câu hỏi được giao");
                    }
                    quizSession = completedSessions.get(0);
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
        if (assignment.getAssignmentType() != AssignmentType.CONTEXT_READING) {
            throw new InvalidRequestException("Chỉ bài tập đọc bối cảnh (CONTEXT_READING) mới hỗ trợ ghi nhận nhịp thời gian đọc");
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
        return assignment.getMinRequirement() != null && assignment.getMinRequirement() > 0
                ? assignment.getMinRequirement()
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
                .build();
    }

    private java.util.Map<UUID, String> resolveTargetTitlesBatch(List<Assignment> assignments) {
        java.util.Map<UUID, String> result = new java.util.HashMap<>();
        if (assignments == null || assignments.isEmpty()) {
            return result;
        }
        try {
            List<UUID> contextIds = assignments.stream()
                    .filter(a -> a.getAssignmentType() == AssignmentType.CONTEXT_READING && a.getTargetId() != null)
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
                .build();
    }

    private String getTargetTitleSafely(AssignmentType type, UUID targetId) {
        if (type == null || targetId == null) {
            return null;
        }
        try {
            return switch (type) {
                case CONTEXT_READING -> historicalContextRepository.findById(targetId)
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
