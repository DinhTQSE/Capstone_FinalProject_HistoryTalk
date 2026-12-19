package com.historytalk.service.assignment;

import com.historytalk.entity.assignment.Assignment;
import com.historytalk.entity.assignment.AssignmentSubmission;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.entity.quiz.QuizSession;
import com.historytalk.repository.QuizRepository;
import com.historytalk.repository.QuizSessionRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AssignmentQuizAutoFinalizeHelperTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 8, 10, 0);

    private final AssignmentSubmissionRepository submissions = mock(AssignmentSubmissionRepository.class);
    private final QuizSessionRepository sessions = mock(QuizSessionRepository.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private AssignmentQuizAutoFinalizeHelper helper;

    @BeforeEach
    void setUp() {
        helper = new AssignmentQuizAutoFinalizeHelper(submissions, sessions, mock(QuizRepository.class), transactions);
    }

    private AssignmentSubmission submission(LocalDateTime deadline, QuizSession session) {
        Assignment assignment = Assignment.builder().id(UUID.randomUUID()).assignmentType(AssignmentType.QUIZ_TEST)
                .timeLimitSeconds(900).deadline(deadline).build();
        AssignmentSubmission s = AssignmentSubmission.builder().id(UUID.randomUUID()).assignment(assignment)
                .status(SubmissionStatus.IN_PROGRESS).startedAt(START).quizSession(session).build();
        when(submissions.findById(s.getId())).thenReturn(Optional.of(s));
        return s;
    }

    private static QuizSession timedSession() {
        return QuizSession.builder().startTime(START).limitedTime(900).build();
    }

    @Test
    @DisplayName("A timed session past its limit and grace is closed with 0")
    void timedSessionIsClosed() {
        AssignmentSubmission s = submission(START.plusDays(5), timedSession());

        assertFalse(helper.finalizeExpiredSubmission(s.getId(), START.plusMinutes(15).plusSeconds(59)));
        assertEquals(SubmissionStatus.IN_PROGRESS, s.getStatus());

        assertTrue(helper.finalizeExpiredSubmission(s.getId(), START.plusMinutes(16)));
        assertEquals(SubmissionStatus.SUBMITTED, s.getStatus());
        assertEquals(0, s.getScore().signum());
        assertEquals(START.plusMinutes(15), s.getSubmittedAt());
        assertEquals(START.plusMinutes(15), s.getQuizSession().getEndTime());
        verify(submissions).save(s);
    }

    @Test
    @DisplayName("An old submission without a session is closed once the deadline has passed too")
    void oldSubmissionWithoutSession() {
        AssignmentSubmission overdue = submission(START.minusDays(7), null);
        assertTrue(helper.finalizeExpiredSubmission(overdue.getId(), START.plusDays(11)));
        assertEquals(SubmissionStatus.LATE_SUBMITTED, overdue.getStatus());

        AssignmentSubmission beforeDeadline = submission(START.plusDays(30), null);
        assertFalse(helper.finalizeExpiredSubmission(beforeDeadline.getId(), START.plusDays(11)));
        assertEquals(SubmissionStatus.IN_PROGRESS, beforeDeadline.getStatus());
    }

    @Test
    @DisplayName("Answered but not handed in stays open for the student")
    void answeredSessionIsKept() {
        QuizSession answered = timedSession();
        answered.setEndTime(START.plusMinutes(5));
        AssignmentSubmission s = submission(START.minusDays(1), answered);

        assertFalse(helper.finalizeExpiredSubmission(s.getId(), START.plusDays(11)));
        verify(submissions, never()).save(any());
    }

    @Test
    @DisplayName("Closing from a read-only list still writes in a transaction of its own")
    void listWritesInNewTransaction() {
        // The list holds its own copy of the row; the new transaction loads another one.
        AssignmentSubmission stored = submission(START.plusDays(5), timedSession());
        AssignmentSubmission listed = AssignmentSubmission.builder().id(stored.getId()).assignment(stored.getAssignment())
                .status(SubmissionStatus.IN_PROGRESS).startedAt(START).quizSession(timedSession()).build();

        helper.finalizeExpiredInList(List.of(listed), START.plusDays(1));

        ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactions).getTransaction(definition.capture());
        assertEquals(TransactionDefinition.PROPAGATION_REQUIRES_NEW, definition.getValue().getPropagationBehavior());
        assertFalse(definition.getValue().isReadOnly());
        verify(submissions).save(stored);
        assertEquals(SubmissionStatus.SUBMITTED, listed.getStatus());
    }
}
