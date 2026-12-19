package com.historytalk.service.assignment;

import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/** Closes timed-out quiz submissions nobody opens again, so gradebooks and statistics do not show them in progress. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "assignment.quiz-auto-finalize.enabled", havingValue = "true", matchIfMissing = true)
public class AssignmentQuizAutoFinalizeScheduler {

    private final AssignmentSubmissionRepository assignmentSubmissionRepository;
    private final AssignmentQuizAutoFinalizeHelper quizAutoFinalizeHelper;

    @Scheduled(fixedDelayString = "${assignment.quiz-auto-finalize.interval-ms:300000}", initialDelay = 60000)
    public void finalizeExpiredQuizzes() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        int closed = 0;
        for (UUID id : assignmentSubmissionRepository.findInProgressQuizSubmissionIds()) {
            try {
                if (quizAutoFinalizeHelper.finalizeExpiredSubmission(id, now)) {
                    closed++;
                }
            } catch (RuntimeException e) {
                log.warn("Could not auto-finalize quiz submission {}", id, e);
            }
        }
        if (closed > 0) {
            log.info("Auto-finalized {} expired quiz submission(s)", closed);
        }
    }
}
