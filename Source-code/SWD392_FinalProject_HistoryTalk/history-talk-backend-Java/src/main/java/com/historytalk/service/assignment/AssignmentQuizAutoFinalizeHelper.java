package com.historytalk.service.assignment;

import com.historytalk.entity.assignment.Assignment;
import com.historytalk.entity.assignment.AssignmentSubmission;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.entity.quiz.QuizSession;
import com.historytalk.repository.QuizSessionRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Lazy auto-finalizes QUIZ_TEST submissions whose QuizSession has passed
 * (startTime + limitedTime + graceSeconds) without being submitted.
 * Runs in REQUIRES_NEW so commits survive even when the caller throws InvalidRequestException.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AssignmentQuizAutoFinalizeHelper {

    public static final int QUIZ_SUBMIT_GRACE_SECONDS = 60;

    private final AssignmentSubmissionRepository assignmentSubmissionRepository;
    private final QuizSessionRepository quizSessionRepository;

    public static boolean isQuizSessionOver(QuizSession session, LocalDateTime nowUtc) {
        return session != null
                && session.getLimitedTime() != null
                && session.getStartTime() != null
                && !nowUtc.isBefore(session.getStartTime()
                        .plusSeconds(session.getLimitedTime())
                        .plusSeconds(QUIZ_SUBMIT_GRACE_SECONDS));
    }

    public static boolean needsAutoFinalize(AssignmentSubmission submission, LocalDateTime nowUtc) {
        if (submission == null || submission.getStatus() != SubmissionStatus.IN_PROGRESS) {
            return false;
        }
        Assignment assignment = submission.getAssignment();
        if (assignment == null || assignment.getAssignmentType() != AssignmentType.QUIZ_TEST) {
            return false;
        }
        QuizSession session = submission.getQuizSession();
        return session != null && session.getEndTime() == null && isQuizSessionOver(session, nowUtc);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean finalizeExpiredSubmission(UUID submissionId, LocalDateTime nowUtc) {
        AssignmentSubmission submission = assignmentSubmissionRepository.findById(submissionId).orElse(null);
        if (!needsAutoFinalize(submission, nowUtc)) {
            return false;
        }
        applyZeroScoreFinalization(submission);
        quizSessionRepository.save(submission.getQuizSession());
        assignmentSubmissionRepository.save(submission);
        log.info("Auto-finalized expired QUIZ_TEST submission {} (assignment {}) with score 0.00",
                submission.getId(), submission.getAssignment().getId());
        return true;
    }

    public void finalizeExpiredInList(List<AssignmentSubmission> submissions, LocalDateTime nowUtc) {
        if (submissions == null || submissions.isEmpty()) {
            return;
        }
        for (AssignmentSubmission s : submissions) {
            if (needsAutoFinalize(s, nowUtc)) {
                if (finalizeExpiredSubmission(s.getId(), nowUtc)) {
                    applyZeroScoreFinalization(s);
                }
            }
        }
    }

    public static void applyZeroScoreFinalization(AssignmentSubmission submission) {
        QuizSession session = submission.getQuizSession();
        Assignment assignment = submission.getAssignment();
        LocalDateTime cutoffTime = session.getStartTime().plusSeconds(session.getLimitedTime());
        session.setEndTime(cutoffTime);
        session.setScore(0.0f);

        SubmissionStatus status = (assignment.getDeadline() != null && cutoffTime.isAfter(assignment.getDeadline()))
                ? SubmissionStatus.LATE_SUBMITTED
                : SubmissionStatus.SUBMITTED;
        submission.setScore(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        submission.setSubmittedAt(cutoffTime);
        submission.setStatus(status);
    }
}
