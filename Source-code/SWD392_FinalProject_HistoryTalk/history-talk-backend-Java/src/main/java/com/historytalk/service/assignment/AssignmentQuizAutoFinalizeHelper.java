package com.historytalk.service.assignment;

import com.historytalk.entity.assignment.Assignment;
import com.historytalk.entity.assignment.AssignmentSubmission;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.entity.quiz.QuizSession;
import com.historytalk.repository.QuizRepository;
import com.historytalk.repository.QuizSessionRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Closes QUIZ_TEST submissions whose time ran out without being submitted, with score 0.00. Runs when someone opens
 * the assignment and periodically from {@link AssignmentQuizAutoFinalizeScheduler}.
 *
 * <p>Every write runs in a transaction of its own: callers are read-only, or throw right afterwards.
 */
@Component
@Slf4j
public class AssignmentQuizAutoFinalizeHelper {

    public static final int QUIZ_SUBMIT_GRACE_SECONDS = 60;
    private static final int DEFAULT_QUIZ_TIME_LIMIT_SECONDS = 900;

    private final AssignmentSubmissionRepository assignmentSubmissionRepository;
    private final QuizSessionRepository quizSessionRepository;
    private final QuizRepository quizRepository;
    private final TransactionTemplate newTransaction;

    public AssignmentQuizAutoFinalizeHelper(AssignmentSubmissionRepository assignmentSubmissionRepository,
                                            QuizSessionRepository quizSessionRepository,
                                            QuizRepository quizRepository,
                                            PlatformTransactionManager transactionManager) {
        this.assignmentSubmissionRepository = assignmentSubmissionRepository;
        this.quizSessionRepository = quizSessionRepository;
        this.quizRepository = quizRepository;
        // Not @Transactional(REQUIRES_NEW): calls inside this class would skip the proxy and join the caller's
        // read-only transaction, where the change is never written.
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Closes the submission in the database when its time is over. */
    public boolean finalizeExpiredSubmission(UUID submissionId, LocalDateTime nowUtc) {
        return Boolean.TRUE.equals(newTransaction.execute(
                tx -> finalizeIfExpired(assignmentSubmissionRepository.findById(submissionId).orElse(null), nowUtc)));
    }

    /** Same, for callers about to lock the submission row themselves: call it before taking the lock. */
    public boolean finalizeExpiredSubmission(UUID assignmentId, UUID studentUid, LocalDateTime nowUtc) {
        return Boolean.TRUE.equals(newTransaction.execute(tx -> finalizeIfExpired(
                assignmentSubmissionRepository.findByAssignmentIdAndStudentUid(assignmentId, studentUid).orElse(null), nowUtc)));
    }

    /** Closes the expired submissions and mirrors the result on the given (already loaded) objects. */
    public void finalizeExpiredInList(List<AssignmentSubmission> submissions, LocalDateTime nowUtc) {
        if (submissions == null) {
            return;
        }
        for (AssignmentSubmission s : submissions) {
            LocalDateTime cutoff = expiredAt(s, nowUtc);
            if (cutoff != null && finalizeExpiredSubmission(s.getId(), nowUtc)) {
                applyZeroScore(s, cutoff);
            }
        }
    }

    private boolean finalizeIfExpired(AssignmentSubmission submission, LocalDateTime nowUtc) {
        LocalDateTime cutoff = expiredAt(submission, nowUtc);
        if (cutoff == null) {
            return false;
        }
        applyZeroScore(submission, cutoff);
        if (submission.getQuizSession() != null) {
            quizSessionRepository.save(submission.getQuizSession());
        }
        assignmentSubmissionRepository.save(submission);
        log.info("Auto-finalized expired QUIZ_TEST submission {} (assignment {}) with score 0.00",
                submission.getId(), submission.getAssignment().getId());
        return true;
    }

    /** When the time of an unfinished quiz submission ran out, or null while it may still be worked on. */
    private LocalDateTime expiredAt(AssignmentSubmission submission, LocalDateTime nowUtc) {
        if (submission == null || submission.getStatus() != SubmissionStatus.IN_PROGRESS) {
            return null;
        }
        Assignment assignment = submission.getAssignment();
        if (assignment == null || assignment.getAssignmentType() != AssignmentType.QUIZ_TEST) {
            return null;
        }
        QuizSession session = submission.getQuizSession();
        if (session != null && session.getEndTime() != null) {
            return null; // Answered, only not handed in yet: the student can still do that.
        }

        LocalDateTime startedAt;
        int limitSeconds;
        if (session != null && session.getStartTime() != null && session.getLimitedTime() != null) {
            startedAt = session.getStartTime();
            limitSeconds = session.getLimitedTime();
        } else {
            // Started before assignments had a timed session of their own. No countdown was shown, so the deadline
            // must have passed as well.
            if (submission.getStartedAt() == null || assignment.getDeadline() == null
                    || !nowUtc.isAfter(assignment.getDeadline())) {
                return null;
            }
            startedAt = submission.getStartedAt();
            limitSeconds = resolveTimeLimitSeconds(assignment);
        }
        LocalDateTime cutoff = startedAt.plusSeconds(limitSeconds);
        return nowUtc.isBefore(cutoff.plusSeconds(QUIZ_SUBMIT_GRACE_SECONDS)) ? null : cutoff;
    }

    private int resolveTimeLimitSeconds(Assignment assignment) {
        if (assignment.getTimeLimitSeconds() != null) {
            return assignment.getTimeLimitSeconds();
        }
        return Optional.ofNullable(assignment.getTargetId())
                .flatMap(quizRepository::findById)
                .map(Quiz::getTimeLimitSeconds)
                .orElse(DEFAULT_QUIZ_TIME_LIMIT_SECONDS);
    }

    /** Closes a submission whose timed session is over; the caller saves it. */
    public static void applyZeroScoreFinalization(AssignmentSubmission submission) {
        QuizSession session = submission.getQuizSession();
        applyZeroScore(submission, session.getStartTime().plusSeconds(session.getLimitedTime()));
    }

    private static void applyZeroScore(AssignmentSubmission submission, LocalDateTime cutoff) {
        QuizSession session = submission.getQuizSession();
        if (session != null) {
            session.setEndTime(cutoff);
            session.setScore(0.0f);
        }
        LocalDateTime deadline = submission.getAssignment().getDeadline();
        submission.setScore(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        submission.setSubmittedAt(cutoff);
        submission.setStatus(deadline != null && cutoff.isAfter(deadline)
                ? SubmissionStatus.LATE_SUBMITTED
                : SubmissionStatus.SUBMITTED);
    }
}
