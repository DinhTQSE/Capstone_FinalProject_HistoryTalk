package com.historytalk.service.assignment;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.assignment.*;
import com.historytalk.entity.assignment.Assignment;
import com.historytalk.entity.assignment.AssignmentAntiCheatLog;
import com.historytalk.entity.assignment.AssignmentSubmission;
import com.historytalk.entity.character.Character;
import com.historytalk.entity.classroom.Classroom;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.ContentScope;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.CharacterRepository;
import com.historytalk.repository.ClassLocalContentRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.QuizRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.assignment.AssignmentAntiCheatLogRepository;
import com.historytalk.repository.assignment.AssignmentRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionBatchStatsProjection;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.repository.classroom.ClassroomRepository;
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
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class TeacherAssignmentServiceImpl implements TeacherAssignmentService {

    private static final int DEFAULT_EXAM_QUESTION_COUNT = 5;
    private static final int MIN_EXAM_QUESTION_COUNT = 3;
    private static final int MAX_EXAM_QUESTION_COUNT = 10;
    private static final int MIN_QUIZ_TIME_LIMIT_SECONDS = 60;
    private static final int MAX_QUIZ_TIME_LIMIT_SECONDS = 10800;
    private static final int DEFAULT_QUIZ_TIME_LIMIT_SECONDS = 900;
    private static final ObjectMapper FALLBACK_OBJECT_MAPPER = new ObjectMapper();

    private final AssignmentRepository assignmentRepository;
    private final AssignmentSubmissionRepository assignmentSubmissionRepository;
    private final AssignmentAntiCheatLogRepository assignmentAntiCheatLogRepository;
    private final ClassroomRepository classroomRepository;
    private final ClassStudentRepository classStudentRepository;
    private final UserRepository userRepository;
    private final HistoricalContextRepository historicalContextRepository;
    private final CharacterRepository characterRepository;
    private final QuizRepository quizRepository;
    private final ClassLocalContentRepository classLocalContentRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.service.common.CascadeSoftDeleteHelper cascadeSoftDeleteHelper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AssignmentQuizAutoFinalizeHelper quizAutoFinalizeHelper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.repository.school.SchoolRepository schoolRepository;

    @Override
    @Transactional
    public TeacherAssignmentResponse createAssignment(CreateAssignmentRequest request, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        if (schoolId == null) {
            throw new AccessDeniedException("Tài khoản không thuộc bất kỳ trường học nào");
        }
        UUID teacherUid = UUID.fromString(userPrincipal.getUid());

        // 1. Validate Teacher sở hữu lớp học & lớp đang hoạt động
        Classroom classroom = validateAndGetClassroomForTeacher(request.getClassId(), schoolId, teacherUid);
        if (classroom.getStatus() != null && !"ACTIVE".equalsIgnoreCase(classroom.getStatus())) {
            throw new InvalidRequestException("Không thể giao bài tập cho lớp học đã lưu trữ hoặc ngừng hoạt động");
        }

        // 2. Validate Target ID theo loại bài tập & lấy Title
        String targetTitle = validateAndGetTargetTitle(request.getAssignmentType(), request.getTargetId(), schoolId);
        ensureClassCanView(request.getAssignmentType(), request.getTargetId(), classroom);

        // 3. Validate Deadline
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);
        if (!request.getDeadline().isAfter(nowUtc)) {
            throw new InvalidRequestException("Hạn nộp bài phải ở thời điểm tương lai");
        }
        validateDeadlineWithinSchoolYear(classroom, schoolId, request.getDeadline());

        Integer quizTimeLimitSeconds = null;
        if (request.getAssignmentType() == AssignmentType.QUIZ_TEST) {
            Integer resolved = request.getTimeLimitSeconds() != null
                    ? request.getTimeLimitSeconds()
                    : getQuizTimeLimitSafely(request.getAssignmentType(), request.getTargetId());
            if (resolved == null) {
                resolved = DEFAULT_QUIZ_TIME_LIMIT_SECONDS;
            }
            validateQuizTimeLimitSeconds(resolved);
            validateDeadlineFitsQuizTimeLimit(nowUtc, request.getDeadline(), resolved);
            quizTimeLimitSeconds = resolved;
        }

        int minRequirement = request.getMinRequirement() != null && request.getMinRequirement() > 0
                ? request.getMinRequirement()
                : switch (request.getAssignmentType()) {
                    case AI_CHAT_ROLEPLAY -> 5;
                    case QUIZ_TEST -> 1;
                    case CONTEXT_READING -> 180;
                    case BATTLE_MAP_MEMORY -> 100;
                    case VISUAL_NOVEL_READING -> 30;
                };

        if (request.getAssignmentType() == AssignmentType.BATTLE_MAP_MEMORY && minRequirement > 100) {
            throw new InvalidRequestException("Ngưỡng độ chính xác bản đồ (minRequirement) tối đa là 100%");
        }

        Integer examQuestionCount = null;
        if (request.getAssignmentType() == AssignmentType.AI_CHAT_ROLEPLAY) {
            examQuestionCount = request.getExamQuestionCount() != null
                    ? request.getExamQuestionCount()
                    : DEFAULT_EXAM_QUESTION_COUNT;
            validateExamQuestionCount(examQuestionCount);
        }

        User teacher = userRepository.findById(teacherUid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông tin Giáo viên"));

        // 4. Lưu Assignment
        Assignment assignment = Assignment.builder()
                .classroom(classroom)
                .teacher(teacher)
                .title(request.getTitle().trim())
                .description(request.getDescription())
                .assignmentType(request.getAssignmentType())
                .targetId(request.getTargetId())
                .deadline(request.getDeadline())
                .minRequirement(minRequirement)
                .examQuestionCount(examQuestionCount)
                .timeLimitSeconds(quizTimeLimitSeconds)
                .status(AssignmentStatus.ACTIVE)
                .build();

        Assignment savedAssignment = assignmentRepository.save(assignment);

        // 5. Eager Initialization: Khởi tạo Submission NOT_STARTED cho toàn bộ học sinh ACTIVE trong lớp
        List<UUID> activeStudentUids = classStudentRepository.findEnrolledStudentUids(classroom.getId());
        List<User> students = userRepository.findAllById(activeStudentUids);

        List<AssignmentSubmission> submissions = new ArrayList<>();
        for (User student : students) {
            submissions.add(AssignmentSubmission.builder()
                    .assignment(savedAssignment)
                    .student(student)
                    .status(SubmissionStatus.NOT_STARTED)
                    .build());
        }

        if (!submissions.isEmpty()) {
            assignmentSubmissionRepository.saveAll(submissions);
        }

        log.info("Created assignment {} for classroom {} with {} eager submissions",
                savedAssignment.getId(), classroom.getClassCode(), submissions.size());

        return TeacherAssignmentResponse.builder()
                .assignmentId(savedAssignment.getId())
                .classroomId(classroom.getId())
                .className(classroom.getClassName())
                .title(savedAssignment.getTitle())
                .description(savedAssignment.getDescription())
                .assignmentType(savedAssignment.getAssignmentType())
                .targetId(savedAssignment.getTargetId())
                .targetTitle(targetTitle)
                .deadline(savedAssignment.getDeadline())
                .minRequirement(savedAssignment.getMinRequirement())
                .examQuestionCount(savedAssignment.getExamQuestionCount())
                .timeLimitSeconds(resolveEffectiveTimeLimit(savedAssignment))
                .status(savedAssignment.getStatus())
                .totalStudents(submissions.size())
                .submittedCount(0)
                .lateSubmittedCount(0)
                .inProgressCount(0)
                .notStartedCount(submissions.size())
                .createdAt(savedAssignment.getCreatedAt())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<TeacherAssignmentResponse> getAssignmentsByClassroom(
            UUID classroomId, AssignmentStatus status, Pageable pageable, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        UUID teacherUid = UUID.fromString(userPrincipal.getUid());

        Classroom classroom = validateAndGetClassroomForTeacher(classroomId, schoolId, teacherUid);

        Page<Assignment> page = assignmentRepository.findAssignmentsByClassroomAndOptionalStatus(
                classroomId, status, pageable);

        List<Assignment> assignments = page.getContent();
        List<TeacherAssignmentResponse> content;

        if (assignments.isEmpty()) {
            content = Collections.emptyList();
        } else {
            List<UUID> assignmentIds = assignments.stream().map(Assignment::getId).toList();

            Map<UUID, AssignmentSubmissionBatchStatsProjection> statsMap = assignmentSubmissionRepository
                    .getSubmissionStatsByAssignmentIds(assignmentIds).stream()
                    .collect(Collectors.toMap(AssignmentSubmissionBatchStatsProjection::getAssignmentId, Function.identity(), (k1, k2) -> k1));

            Set<UUID> contextIds = assignments.stream()
                    .filter(a -> isContextBasedType(a.getAssignmentType()) && a.getTargetId() != null)
                    .map(Assignment::getTargetId)
                    .collect(Collectors.toSet());
            Map<UUID, String> contextMap = contextIds.isEmpty() ? Collections.emptyMap() :
                    historicalContextRepository.findAllById(contextIds).stream()
                            .collect(Collectors.toMap(HistoricalContext::getContextId, HistoricalContext::getName, (k1, k2) -> k1));

            Set<UUID> charIds = assignments.stream()
                    .filter(a -> a.getAssignmentType() == AssignmentType.AI_CHAT_ROLEPLAY && a.getTargetId() != null)
                    .map(Assignment::getTargetId)
                    .collect(Collectors.toSet());
            Map<UUID, String> charMap = charIds.isEmpty() ? Collections.emptyMap() :
                    characterRepository.findAllById(charIds).stream()
                            .collect(Collectors.toMap(Character::getCharacterId, Character::getName, (k1, k2) -> k1));

            Set<UUID> quizIds = assignments.stream()
                    .filter(a -> a.getAssignmentType() == AssignmentType.QUIZ_TEST && a.getTargetId() != null)
                    .map(Assignment::getTargetId)
                    .collect(Collectors.toSet());
            Map<UUID, Quiz> quizEntityMap = quizIds.isEmpty() ? Collections.emptyMap() :
                    quizRepository.findAllById(quizIds).stream()
                            .collect(Collectors.toMap(Quiz::getQuizId, Function.identity(), (k1, k2) -> k1));

            content = assignments.stream().map(a -> {
                AssignmentSubmissionBatchStatsProjection stats = statsMap.get(a.getId());
                long total = stats != null && stats.getTotalSubmissions() != null ? stats.getTotalSubmissions() : 0L;
                long submitted = stats != null && stats.getSubmittedCount() != null ? stats.getSubmittedCount() : 0L;
                long late = stats != null && stats.getLateSubmittedCount() != null ? stats.getLateSubmittedCount() : 0L;
                long inProgress = stats != null && stats.getInProgressCount() != null ? stats.getInProgressCount() : 0L;
                long notStarted = stats != null && stats.getNotStartedCount() != null ? stats.getNotStartedCount() : 0L;
                long missed = stats != null && stats.getMissedCount() != null ? stats.getMissedCount() : 0L;
                long exempted = stats != null && stats.getExemptedCount() != null ? stats.getExemptedCount() : 0L;

                String targetTitle = "Nội dung bài tập";
                if (a.getAssignmentType() != null && a.getTargetId() != null) {
                    switch (a.getAssignmentType()) {
                        case CONTEXT_READING, BATTLE_MAP_MEMORY, VISUAL_NOVEL_READING ->
                                targetTitle = contextMap.getOrDefault(a.getTargetId(), "Unknown Context");
                        case AI_CHAT_ROLEPLAY -> targetTitle = charMap.getOrDefault(a.getTargetId(), "Unknown Character");
                        case QUIZ_TEST -> {
                            Quiz q = quizEntityMap.get(a.getTargetId());
                            targetTitle = q != null ? q.getTitle() : "Unknown Quiz";
                        }
                    }
                }
                Integer quizTimeLimit = a.getAssignmentType() == AssignmentType.QUIZ_TEST
                        ? (a.getTimeLimitSeconds() != null
                                ? a.getTimeLimitSeconds()
                                : (a.getTargetId() != null
                                        ? Optional.ofNullable(quizEntityMap.get(a.getTargetId())).map(Quiz::getTimeLimitSeconds).orElse(null)
                                        : null))
                        : null;

                return TeacherAssignmentResponse.builder()
                        .assignmentId(a.getId())
                        .classroomId(a.getClassroom().getId())
                        .className(classroom.getClassName())
                        .title(a.getTitle())
                        .description(a.getDescription())
                        .assignmentType(a.getAssignmentType())
                        .targetId(a.getTargetId())
                        .targetTitle(targetTitle)
                        .deadline(a.getDeadline())
                        .minRequirement(a.getMinRequirement())
                        .examQuestionCount(a.getExamQuestionCount())
                        .timeLimitSeconds(quizTimeLimit)
                        .status(a.getStatus())
                        .totalStudents(total)
                        .submittedCount(submitted)
                        .lateSubmittedCount(late)
                        .inProgressCount(inProgress)
                        .notStartedCount(notStarted)
                        .missedCount(missed)
                        .exemptedCount(exempted)
                        .createdAt(a.getCreatedAt())
                        .build();
            }).toList();
        }



        return PaginatedResponse.<TeacherAssignmentResponse>builder()
                .content(content)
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
    public AssignmentGradebookResponse getAssignmentGradebook(UUID assignmentId, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        UUID teacherUid = UUID.fromString(userPrincipal.getUid());

        Assignment assignment = assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Bài tập không tồn tại hoặc đã bị xóa"));

        Classroom classroom = validateAndGetClassroomForTeacher(assignment.getClassroom().getId(), schoolId, teacherUid);
        String targetTitle = getTargetTitleSafely(assignment.getAssignmentType(), assignment.getTargetId());

        List<AssignmentSubmission> submissions = assignmentSubmissionRepository.findByAssignmentId(assignmentId);
        if (quizAutoFinalizeHelper != null && assignment.getAssignmentType() == AssignmentType.QUIZ_TEST) {
            quizAutoFinalizeHelper.finalizeExpiredInList(submissions, LocalDateTime.now(ZoneOffset.UTC));
        }

        List<SubmissionItemResponse> submissionItems = submissions.stream()
                .map(this::mapToSubmissionItemResponse)
                .toList();


        int submittedCount = (int) submissions.stream()
                .filter(s -> s.getStatus() == SubmissionStatus.SUBMITTED || s.getStatus() == SubmissionStatus.LATE_SUBMITTED)
                .count();

        return AssignmentGradebookResponse.builder()
                .assignmentId(assignment.getId())
                .classroomId(classroom.getId())
                .className(classroom.getClassName())
                .title(assignment.getTitle())
                .description(assignment.getDescription())
                .assignmentType(assignment.getAssignmentType())
                .targetId(assignment.getTargetId())
                .targetTitle(targetTitle)
                .deadline(assignment.getDeadline())
                .minRequirement(assignment.getMinRequirement())
                .examQuestionCount(assignment.getExamQuestionCount())
                .timeLimitSeconds(resolveEffectiveTimeLimit(assignment))
                .status(assignment.getStatus())
                .totalAssignedStudents(submissions.size())
                .totalSubmittedStudents(submittedCount)
                .submissions(submissionItems)
                .build();
    }

    @Override
    @Transactional
    public TeacherAssignmentResponse updateAssignment(UUID assignmentId, UpdateAssignmentRequest request, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        UUID teacherUid = UUID.fromString(userPrincipal.getUid());

        Assignment assignment = assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Bài tập không tồn tại hoặc đã bị xóa"));

        // 1. Validate Teacher sở hữu lớp học & lớp đang hoạt động
        Classroom classroom = validateAndGetClassroomForTeacher(assignment.getClassroom().getId(), schoolId, teacherUid);

        if (assignment.getStatus() == AssignmentStatus.CANCELLED) {
            throw new InvalidRequestException("Bài tập đã bị hủy, không thể chỉnh sửa hoặc mở lại");
        }

        if (request.getTitle() != null && !request.getTitle().trim().isEmpty()) {
            assignment.setTitle(request.getTitle().trim());
        }
        if (request.getDescription() != null) {
            assignment.setDescription(request.getDescription());
        }
        if (request.getMinRequirement() != null && request.getMinRequirement() > 0) {
            if (assignment.getAssignmentType() == AssignmentType.BATTLE_MAP_MEMORY && request.getMinRequirement() > 100) {
                throw new InvalidRequestException("Ngưỡng độ chính xác bản đồ (minRequirement) tối đa là 100%");
            }
            assignment.setMinRequirement(request.getMinRequirement());
        }
        if (request.getExamQuestionCount() != null && assignment.getAssignmentType() == AssignmentType.AI_CHAT_ROLEPLAY) {
            validateExamQuestionCount(request.getExamQuestionCount());
            assignment.setExamQuestionCount(request.getExamQuestionCount());
        }
        if (request.getTimeLimitSeconds() != null && assignment.getAssignmentType() == AssignmentType.QUIZ_TEST) {
            validateQuizTimeLimitSeconds(request.getTimeLimitSeconds());
            if (!request.getTimeLimitSeconds().equals(assignment.getTimeLimitSeconds())) {
                boolean hasStarted = assignmentSubmissionRepository.existsByAssignmentIdAndStatusNotIn(
                        assignment.getId(),
                        List.of(SubmissionStatus.NOT_STARTED, SubmissionStatus.EXEMPTED));
                if (hasStarted) {
                    throw new InvalidRequestException("Không thể thay đổi thời gian làm bài khi đã có học sinh bắt đầu làm bài");
                }
                assignment.setTimeLimitSeconds(request.getTimeLimitSeconds());
            }
        }
        if (request.getStatus() != null) {
            if (request.getStatus() == AssignmentStatus.ACTIVE) {
                Classroom assignmentClassroom = assignment.getClassroom();
                if (assignmentClassroom != null && assignmentClassroom.getStatus() != null
                        && !"ACTIVE".equalsIgnoreCase(assignmentClassroom.getStatus())) {
                    throw new InvalidRequestException("Không thể mở lại bài tập của lớp học đã lưu trữ hoặc ngừng hoạt động");
                }
                if (assignment.getAssignmentType() != null) {
                    validateAndGetTargetTitle(assignment.getAssignmentType(), assignment.getTargetId(), schoolId);
                    ensureClassCanView(assignment.getAssignmentType(), assignment.getTargetId(), assignmentClassroom);
                }
            }
            assignment.setStatus(request.getStatus());
        }

        // Gia hạn Deadline & Auto-Revert LATE_SUBMITTED sang SUBMITTED
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);
        if (request.getDeadline() != null) {
            LocalDateTime oldDeadline = assignment.getDeadline();
            LocalDateTime newDeadline = request.getDeadline();
            if (!newDeadline.isAfter(nowUtc)) {
                throw new InvalidRequestException("Hạn nộp mới phải ở tương lai");
            }
            validateDeadlineWithinSchoolYear(classroom, schoolId, newDeadline);
            if (assignment.getAssignmentType() == AssignmentType.QUIZ_TEST) {
                Integer effectiveLimit = resolveEffectiveTimeLimit(assignment);
                if (effectiveLimit != null) {
                    validateDeadlineFitsQuizTimeLimit(nowUtc, newDeadline, effectiveLimit);
                }
            }
            assignment.setDeadline(newDeadline);

            if (newDeadline.isAfter(oldDeadline)) {
                List<AssignmentSubmission> lateSubmissions = assignmentSubmissionRepository.findByAssignmentIdAndStatus(
                        assignment.getId(), SubmissionStatus.LATE_SUBMITTED);
                for (AssignmentSubmission sub : lateSubmissions) {
                    if (sub.getSubmittedAt() != null && !sub.getSubmittedAt().isAfter(newDeadline)) {
                        sub.setStatus(SubmissionStatus.SUBMITTED);
                        assignmentSubmissionRepository.save(sub);
                    }
                }
            }
        } else if (request.getTimeLimitSeconds() != null && assignment.getAssignmentType() == AssignmentType.QUIZ_TEST) {
            Integer effectiveLimit = resolveEffectiveTimeLimit(assignment);
            if (effectiveLimit != null && assignment.getDeadline() != null) {
                validateDeadlineFitsQuizTimeLimit(nowUtc, assignment.getDeadline(), effectiveLimit);
            }
        }

        Assignment updated = assignmentRepository.save(assignment);
        return mapToTeacherAssignmentResponse(updated, updated.getClassroom().getClassName());
    }

    @Override
    @Transactional
    public void cancelAssignment(UUID assignmentId, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        UUID teacherUid = UUID.fromString(userPrincipal.getUid());

        Assignment assignment = assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Bài tập không tồn tại hoặc đã bị xóa"));

        // 1. Validate Teacher sở hữu lớp học & lớp đang hoạt động
        Classroom classroom = validateAndGetClassroomForTeacher(assignment.getClassroom().getId(), schoolId, teacherUid);

        // Soft delete + cancel: set status CANCELLED and deletedAt = now, and cascade to child sessions
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        if (cascadeSoftDeleteHelper != null) {
            cascadeSoftDeleteHelper.softDeleteAssignmentAndChildren(assignment, now);
        } else {
            assignment.setStatus(AssignmentStatus.CANCELLED);
            assignment.setDeletedAt(now);
            assignmentRepository.save(assignment);
        }
        log.info("Teacher {} cancelled and soft-deleted assignment {}", teacherUid, assignmentId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AntiCheatEventLogResponse> getSubmissionAntiCheatLogs(
            UUID assignmentId, UUID submissionId, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        UUID teacherUid = UUID.fromString(userPrincipal.getUid());

        Assignment assignment = assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Bài tập không tồn tại hoặc đã bị xóa"));
        // 1. Validate Teacher sở hữu lớp học & lớp đang hoạt động
        Classroom classroom = validateAndGetClassroomForTeacher(assignment.getClassroom().getId(), schoolId, teacherUid);

        AssignmentSubmission submission = assignmentSubmissionRepository.findByIdAndAssignmentId(submissionId, assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bài nộp của học sinh trong bài tập này"));

        if (assignmentAntiCheatLogRepository == null) {
            return Collections.emptyList();
        }

        List<AssignmentAntiCheatLog> logs = assignmentAntiCheatLogRepository.findBySubmissionIdOrderByLeftAtDesc(submission.getId());
        return logs.stream()
                .map(entry -> AntiCheatEventLogResponse.builder()
                        .logId(entry.getId())
                        .eventType(entry.getEventType())
                        .leftAt(entry.getLeftAt())
                        .returnedAt(entry.getReturnedAt())
                        .awayDurationSeconds(entry.getAwayDurationSeconds())
                        .createdAt(entry.getCreatedAt())
                        .build())
                .toList();
    }

    @Override
    @Transactional
    public SubmissionItemResponse invalidateSubmission(
            UUID assignmentId, UUID submissionId, InvalidateSubmissionRequest request, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        UUID teacherUid = UUID.fromString(userPrincipal.getUid());

        Assignment assignment = assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Bài tập không tồn tại hoặc đã bị xóa"));
        // 1. Validate Teacher sở hữu lớp học & lớp đang hoạt động
        Classroom classroom = validateAndGetClassroomForTeacher(assignment.getClassroom().getId(), schoolId, teacherUid);

        AssignmentSubmission submission = assignmentSubmissionRepository.findByIdAndAssignmentId(submissionId, assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bài nộp của học sinh trong bài tập này"));

        if (submission.getStatus() == SubmissionStatus.INVALIDATED) {
            throw new InvalidRequestException("Bài làm này đã bị hủy do gian lận trước đó");
        }
        if (submission.getStatus() == SubmissionStatus.NOT_STARTED || submission.getStatus() == SubmissionStatus.EXEMPTED) {
            throw new InvalidRequestException("Không thể hủy bài làm ở trạng thái chưa bắt đầu hoặc được miễn");
        }
        int tabSwitchCount = submission.getTabSwitchCount() != null ? submission.getTabSwitchCount() : 0;
        if (tabSwitchCount <= 0) {
            throw new InvalidRequestException("Chỉ có thể hủy bài khi hệ thống ghi nhận học sinh có vi phạm rời màn hình");
        }

        User teacher = userRepository.findById(teacherUid).orElse(null);
        String reason = (request != null && request.getReason() != null && !request.getReason().trim().isEmpty())
                ? request.getReason().trim()
                : "Phát hiện gian lận (rời màn hình làm bài quá 2 giây)";

        submission.setOriginalScore(submission.getScore());
        submission.setPreviousStatus(submission.getStatus());
        submission.setScore(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        submission.setStatus(SubmissionStatus.INVALIDATED);
        submission.setInvalidatedAt(LocalDateTime.now(ZoneOffset.UTC));
        submission.setInvalidatedBy(teacher);
        submission.setInvalidationReason(reason);

        assignmentSubmissionRepository.save(submission);
        log.info("Teacher {} invalidated submission {} of assignment {} (violations={}, awaySeconds={}s, originalScore={})",
                teacherUid, submissionId, assignmentId, tabSwitchCount, submission.getTotalAwaySeconds(), submission.getOriginalScore());

        return mapToSubmissionItemResponse(submission);
    }

    @Override
    @Transactional
    public SubmissionItemResponse restoreSubmission(
            UUID assignmentId, UUID submissionId, UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        UUID schoolId = userPrincipal.getSchoolId();
        UUID teacherUid = UUID.fromString(userPrincipal.getUid());

        Assignment assignment = assignmentRepository.findByIdAndDeletedAtIsNull(assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Bài tập không tồn tại hoặc đã bị xóa"));
        // 1. Validate Teacher sở hữu lớp học & lớp đang hoạt động
        Classroom classroom = validateAndGetClassroomForTeacher(assignment.getClassroom().getId(), schoolId, teacherUid);

        AssignmentSubmission submission = assignmentSubmissionRepository.findByIdAndAssignmentId(submissionId, assignmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bài nộp của học sinh trong bài tập này"));

        if (submission.getStatus() != SubmissionStatus.INVALIDATED) {
            throw new InvalidRequestException("Chỉ có thể khôi phục bài làm đang ở trạng thái đã bị hủy");
        }

        SubmissionStatus restoredStatus = submission.getPreviousStatus() != null
                ? submission.getPreviousStatus()
                : SubmissionStatus.SUBMITTED;
        submission.setStatus(restoredStatus);
        submission.setScore(submission.getOriginalScore());
        submission.setOriginalScore(null);
        submission.setPreviousStatus(null);
        submission.setInvalidatedAt(null);
        submission.setInvalidatedBy(null);
        submission.setInvalidationReason(null);

        assignmentSubmissionRepository.save(submission);
        log.info("Teacher {} restored invalidated submission {} of assignment {} to status={}, score={}",
                teacherUid, submissionId, assignmentId, restoredStatus, submission.getScore());

        return mapToSubmissionItemResponse(submission);
    }

    private SubmissionItemResponse mapToSubmissionItemResponse(AssignmentSubmission sub) {
        int tabSwitchCount = sub.getTabSwitchCount() != null ? sub.getTabSwitchCount() : 0;
        int totalAwaySeconds = sub.getTotalAwaySeconds() != null ? sub.getTotalAwaySeconds() : 0;
        return SubmissionItemResponse.builder()
                .submissionId(sub.getId())
                .studentId(sub.getStudent().getUid())
                .studentCode(sub.getStudent().getStudentCode())
                .fullName(sub.getStudent().getFullName())
                .email(sub.getStudent().getEmail())
                .status(sub.getStatus())
                .score(sub.getScore())
                .messageCount(sub.getMessageCount())
                .readingDurationSeconds(sub.getReadingDurationSeconds())
                .startedAt(sub.getStartedAt())
                .submittedAt(sub.getSubmittedAt())
                .tabSwitchCount(tabSwitchCount)
                .totalAwaySeconds(totalAwaySeconds)
                .hasViolation(tabSwitchCount > 0)
                .originalScore(sub.getOriginalScore())
                .invalidatedAt(sub.getInvalidatedAt())
                .invalidationReason(sub.getInvalidationReason())
                .chatSessionId(sub.getChatSessionId())
                .examSessionId(sub.getExamSessionId())
                .examScore(sub.getExamScore())
                .examCorrectCount(sub.getExamCorrectCount())
                .examPartialCount(sub.getExamPartialCount())
                .examIncorrectCount(sub.getExamIncorrectCount())
                .examTotalQuestions(sub.getExamTotalQuestions())
                .mapAccuracyPercent(sub.getMapAccuracyPercent())
                .mapCompareCount(sub.getMapCompareCount() != null ? sub.getMapCompareCount() : 0)
                .mapAttempt(deserializeJsonSafely(sub.getMapAttemptJson()))
                .mapResult(deserializeJsonSafely(sub.getMapResultJson()))
                .vnCompletedNodesCount(sub.getVnCompletedNodesCount())
                .vnQuizCorrectCount(sub.getVnQuizCorrectCount())
                .vnQuizTotalCount(sub.getVnQuizTotalCount())
                .vnEndNodeId(sub.getVnEndNodeId())
                .build();
    }

    // Helper methods
    private Classroom validateAndGetClassroomForTeacher(UUID classroomId, UUID schoolId, UUID teacherUid) {
        Classroom classroom = classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classroomId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Lớp học không tồn tại hoặc đã bị xóa"));

        if (classroom.getTeacher() == null || !classroom.getTeacher().getUid().equals(teacherUid)) {
            throw new AccessDeniedException("Bạn không được phân công phụ trách lớp học này!");
        }
        return classroom;
    }

    /**
     * School content shared with chosen classes only (CLASS_ONLY) opens for students of those classes alone
     * (ContentAccessPolicy), and an assignment does not widen that. Assigning it to another class would give that
     * class work its students cannot open, so it is refused. A quiz follows the scope of its context.
     */
    private void ensureClassCanView(AssignmentType type, UUID targetId, Classroom classroom) {
        if (type == null || targetId == null || classroom == null) {
            return;
        }
        switch (type) {
            case CONTEXT_READING, BATTLE_MAP_MEMORY, VISUAL_NOVEL_READING -> historicalContextRepository.findById(targetId)
                    .ifPresent(ctx -> requireSharedWith(ctx.getSchool() != null, ctx.getContentScope(), ctx.getContextId(),
                            EntityType.CONTEXT, "Bối cảnh \"" + ctx.getName() + "\"", classroom));
            case AI_CHAT_ROLEPLAY -> characterRepository.findById(targetId)
                    .ifPresent(chr -> requireSharedWith(chr.getSchool() != null, chr.getContentScope(), chr.getCharacterId(),
                            EntityType.CHARACTER, "Nhân vật \"" + chr.getName() + "\"", classroom));
            case QUIZ_TEST -> quizRepository.findById(targetId)
                    .map(Quiz::getHistoricalContext)
                    .ifPresent(ctx -> requireSharedWith(ctx.getSchool() != null, ctx.getContentScope(), ctx.getContextId(),
                            EntityType.CONTEXT, "Bối cảnh \"" + ctx.getName() + "\" của bộ đề này", classroom));
            default -> { }
        }
    }

    private void requireSharedWith(boolean schoolContent, ContentScope scope, UUID entityId, EntityType entityType,
                                   String what, Classroom classroom) {
        if (!schoolContent || scope != ContentScope.CLASS_ONLY) {
            return;
        }
        if (!classLocalContentRepository.findClassIdsByEntityIdAndEntityType(entityId, entityType).contains(classroom.getId())) {
            throw new InvalidRequestException(what + " chưa chia sẻ cho lớp " + classroom.getClassName()
                    + ", nên học sinh lớp này không mở được. Hãy thêm lớp vào mục \"Ai thấy nội dung này\" hoặc chọn \"Toàn trường\".");
        }
    }

    private String validateAndGetTargetTitle(AssignmentType type, UUID targetId, UUID schoolId) {
        switch (type) {
            case CONTEXT_READING -> {
                HistoricalContext context = validateAndGetHistoricalContext(targetId, schoolId);
                return context.getName();
            }
            case BATTLE_MAP_MEMORY -> {
                HistoricalContext context = validateAndGetHistoricalContext(targetId, schoolId);
                if (!BattleMapScorer.isGradableMap(context.getBattleMap(), FALLBACK_OBJECT_MAPPER)) {
                    throw new InvalidRequestException(
                            "Bối cảnh này chưa có lược đồ trận đánh có thể chấm điểm (cần mode='custom', ảnh nền và ít nhất 1 ký hiệu chiến thuật)");
                }
                return context.getName();
            }
            case VISUAL_NOVEL_READING -> {
                HistoricalContext context = validateAndGetHistoricalContext(targetId, schoolId);
                if (!StoryScriptGrader.isPlayablePublished(context.getStoryScript(), FALLBACK_OBJECT_MAPPER)) {
                    throw new InvalidRequestException(
                            "Bối cảnh này chưa có kịch bản Visual Novel đã xuất bản để giao bài tập");
                }
                return context.getName();
            }
            case AI_CHAT_ROLEPLAY -> {
                Character character = characterRepository.findById(targetId)
                        .orElseThrow(() -> new ResourceNotFoundException("Nhân vật lịch sử không tồn tại với ID: " + targetId));
                if (character.getSchool() != null) {
                    if (!character.getSchool().getId().equals(schoolId)) {
                        throw new AccessDeniedException("Nhân vật địa phương này không thuộc trường của bạn");
                    }
                    if (!Boolean.TRUE.equals(character.getIsPublished())) {
                        throw new InvalidRequestException("Nhân vật địa phương chưa được School Admin phê duyệt");
                    }
                }
                return character.getName();
            }
            case QUIZ_TEST -> {
                Quiz quiz = quizRepository.findById(targetId)
                        .orElseThrow(() -> new ResourceNotFoundException("Bộ câu hỏi Quiz không tồn tại với ID: " + targetId));
                if (quiz.getDeletedAt() != null) {
                    throw new ResourceNotFoundException("Bộ câu hỏi Quiz đã bị xóa với ID: " + targetId);
                }
                if (!Boolean.TRUE.equals(quiz.getIsPublished())) {
                    throw new InvalidRequestException("Bộ câu hỏi Quiz chưa được công bố/phê duyệt");
                }
                // Students open the quiz through the learner endpoint, which hides quizzes of a hidden context
                if (quiz.getHistoricalContext() != null
                        && (quiz.getHistoricalContext().getDeletedAt() != null
                            || !Boolean.TRUE.equals(quiz.getHistoricalContext().getIsPublished()))) {
                    throw new InvalidRequestException("Bối cảnh của bộ câu hỏi Quiz chưa được công bố hoặc đã bị xóa");
                }
                if (quiz.getHistoricalContext() != null && quiz.getHistoricalContext().getSchool() != null) {
                    if (!quiz.getHistoricalContext().getSchool().getId().equals(schoolId)) {
                        throw new AccessDeniedException("Bộ câu hỏi Quiz này thuộc bối cảnh địa phương của trường khác");
                    }
                } else if (quiz.getCreatedBy() != null && quiz.getCreatedBy().getSchool() != null) {
                    if (!quiz.getCreatedBy().getSchool().getId().equals(schoolId)) {
                        throw new AccessDeniedException("Bộ câu hỏi Quiz này không thuộc trường của bạn");
                    }
                }
                return quiz.getTitle();
            }
            default -> throw new InvalidRequestException("Loại bài tập không hợp lệ: " + type);
        }
    }

    private String getTargetTitleSafely(AssignmentType type, UUID targetId) {
        try {
            switch (type) {
                case CONTEXT_READING, BATTLE_MAP_MEMORY, VISUAL_NOVEL_READING -> {
                    return historicalContextRepository.findById(targetId).map(HistoricalContext::getName).orElse("Unknown Context");
                }
                case AI_CHAT_ROLEPLAY -> {
                    return characterRepository.findById(targetId).map(Character::getName).orElse("Unknown Character");
                }
                case QUIZ_TEST -> {
                    return quizRepository.findById(targetId).map(Quiz::getTitle).orElse("Unknown Quiz");
                }
            }
        } catch (Exception e) {
            log.warn("Could not resolve target title for type {} id {}", type, targetId, e);
        }
        return "Nội dung bài tập";
    }

    private TeacherAssignmentResponse mapToTeacherAssignmentResponse(Assignment a, String className) {
        long total = assignmentSubmissionRepository.countByAssignmentId(a.getId());
        long submitted = assignmentSubmissionRepository.countByAssignmentIdAndStatus(a.getId(), SubmissionStatus.SUBMITTED);
        long late = assignmentSubmissionRepository.countByAssignmentIdAndStatus(a.getId(), SubmissionStatus.LATE_SUBMITTED);
        long inProgress = assignmentSubmissionRepository.countByAssignmentIdAndStatus(a.getId(), SubmissionStatus.IN_PROGRESS);
        long notStarted = assignmentSubmissionRepository.countByAssignmentIdAndStatus(a.getId(), SubmissionStatus.NOT_STARTED);
        long missed = assignmentSubmissionRepository.countByAssignmentIdAndStatus(a.getId(), SubmissionStatus.MISSED);
        long exempted = assignmentSubmissionRepository.countByAssignmentIdAndStatus(a.getId(), SubmissionStatus.EXEMPTED);

        return TeacherAssignmentResponse.builder()
                .assignmentId(a.getId())
                .classroomId(a.getClassroom().getId())
                .className(className)
                .title(a.getTitle())
                .description(a.getDescription())
                .assignmentType(a.getAssignmentType())
                .targetId(a.getTargetId())
                .targetTitle(getTargetTitleSafely(a.getAssignmentType(), a.getTargetId()))
                .deadline(a.getDeadline())
                .minRequirement(a.getMinRequirement())
                .examQuestionCount(a.getExamQuestionCount())
                .timeLimitSeconds(resolveEffectiveTimeLimit(a))
                .status(a.getStatus())
                .totalStudents(total)
                .submittedCount(submitted)
                .lateSubmittedCount(late)
                .inProgressCount(inProgress)
                .notStartedCount(notStarted)
                .missedCount(missed)
                .exemptedCount(exempted)
                .createdAt(a.getCreatedAt())
                .build();
    }

    private HistoricalContext validateAndGetHistoricalContext(UUID targetId, UUID schoolId) {
        HistoricalContext context = historicalContextRepository.findById(targetId)
                .orElseThrow(() -> new ResourceNotFoundException("Bối cảnh lịch sử không tồn tại với ID: " + targetId));
        if (context.getDeletedAt() != null) {
            throw new ResourceNotFoundException("Bối cảnh lịch sử đã bị xóa với ID: " + targetId);
        }
        if (context.getSchool() != null) {
            if (!context.getSchool().getId().equals(schoolId)) {
                throw new AccessDeniedException("Bối cảnh địa phương này không thuộc trường của bạn");
            }
            if (!Boolean.TRUE.equals(context.getIsPublished())) {
                throw new InvalidRequestException("Bối cảnh địa phương chưa được School Admin phê duyệt");
            }
        }
        return context;
    }

    private void validateExamQuestionCount(int count) {
        if (count < MIN_EXAM_QUESTION_COUNT) {
            throw new InvalidRequestException("Số câu vấn đáp tối thiểu là " + MIN_EXAM_QUESTION_COUNT);
        }
        if (count > MAX_EXAM_QUESTION_COUNT) {
            throw new InvalidRequestException("Số câu vấn đáp tối đa là " + MAX_EXAM_QUESTION_COUNT);
        }
    }

    private void validateQuizTimeLimitSeconds(int seconds) {
        if (seconds < MIN_QUIZ_TIME_LIMIT_SECONDS) {
            throw new InvalidRequestException("Thời gian làm bài tối thiểu là 60 giây (1 phút)");
        }
        if (seconds > MAX_QUIZ_TIME_LIMIT_SECONDS) {
            throw new InvalidRequestException("Thời gian làm bài tối đa là 10800 giây (3 giờ)");
        }
    }

    private void validateDeadlineWithinSchoolYear(Classroom classroom, UUID schoolId, LocalDateTime deadline) {
        if (classroom == null || deadline == null) {
            return;
        }
        com.historytalk.entity.school.School school = classroom.getSchool();
        if (school == null && schoolRepository != null && schoolId != null) {
            school = schoolRepository.findById(schoolId).orElse(null);
        }
        if (school != null && school.getSubscriptionEndDate() != null
                && deadline.isAfter(school.getSubscriptionEndDate().atTime(23, 59, 59))) {
            throw new InvalidRequestException(
                    "Hạn nộp bài không được vượt quá ngày kết thúc năm học của trường ("
                            + school.getSubscriptionEndDate() + ")");
        }
    }

    private void validateDeadlineFitsQuizTimeLimit(LocalDateTime nowUtc, LocalDateTime deadline, int timeLimitSeconds) {
        long availableSeconds = Duration.between(nowUtc, deadline).getSeconds();
        if (availableSeconds < timeLimitSeconds) {
            int minutes = Math.max(1, (int) Math.ceil(timeLimitSeconds / 60.0));
            throw new InvalidRequestException(
                    "Hạn nộp bài phải cách thời điểm hiện tại ít nhất bằng thời gian làm bài (" + minutes + " phút)");
        }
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
        if (type != AssignmentType.QUIZ_TEST || targetId == null) {
            return null;
        }
        try {
            return quizRepository.findById(targetId).map(Quiz::getTimeLimitSeconds).orElse(null);
        } catch (Exception e) {
            log.warn("Could not resolve quiz timeLimitSeconds for id {}", targetId, e);
            return null;
        }
    }

    private boolean isContextBasedType(AssignmentType type) {
        return type == AssignmentType.CONTEXT_READING
                || type == AssignmentType.BATTLE_MAP_MEMORY
                || type == AssignmentType.VISUAL_NOVEL_READING;
    }

    private Object deserializeJsonSafely(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return FALLBACK_OBJECT_MAPPER.readValue(json, new TypeReference<Object>() {});
        } catch (Exception e) {
            log.warn("Could not deserialize assignment submission JSON field: {}", e.getMessage());
            return null;
        }
    }

    private UserPrincipal resolvePrincipal(UserPrincipal principal) {
        if (principal != null && principal.getSchoolId() != null) {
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
