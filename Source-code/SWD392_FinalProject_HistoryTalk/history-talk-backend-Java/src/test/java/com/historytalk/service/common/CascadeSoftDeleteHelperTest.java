package com.historytalk.service.common;

import com.historytalk.entity.assignment.Assignment;
import com.historytalk.entity.assignment.AssignmentSubmission;
import com.historytalk.entity.chat.ChatSession;
import com.historytalk.entity.chat.Message;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.quiz.QuizAnswerDetail;
import com.historytalk.entity.quiz.QuizSession;
import com.historytalk.repository.ChatSessionRepository;
import com.historytalk.repository.QuizSessionRepository;
import com.historytalk.repository.assignment.AssignmentRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CascadeSoftDeleteHelperTest {

    @Mock
    private AssignmentRepository assignmentRepository;
    @Mock
    private AssignmentSubmissionRepository assignmentSubmissionRepository;
    @Mock
    private QuizSessionRepository quizSessionRepository;
    @Mock
    private ChatSessionRepository chatSessionRepository;

    @InjectMocks
    private CascadeSoftDeleteHelper helper;

    @Test
    void softDeleteAssignmentsByTypeAndTarget_cascadesToAssignmentAndSessions() {
        UUID quizId = UUID.randomUUID();
        UUID assignmentId = UUID.randomUUID();
        UUID quizSessionId = UUID.randomUUID();
        UUID chatSessionId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

        Assignment assignment = Assignment.builder()
                .id(assignmentId)
                .assignmentType(AssignmentType.QUIZ_TEST)
                .targetId(quizId)
                .status(AssignmentStatus.ACTIVE)
                .build();

        QuizAnswerDetail detail = new QuizAnswerDetail();
        QuizSession quizSession = QuizSession.builder()
                .sessionId(quizSessionId)
                .answerDetails(List.of(detail))
                .build();

        Message msg = new Message();
        ChatSession chatSession = ChatSession.builder()
                .sessionId(chatSessionId)
                .messages(List.of(msg))
                .build();

        AssignmentSubmission submission = AssignmentSubmission.builder()
                .id(UUID.randomUUID())
                .assignment(assignment)
                .quizSession(quizSession)
                .chatSessionId(chatSessionId)
                .build();

        when(assignmentRepository.findByAssignmentTypeAndTargetIdAndDeletedAtIsNull(AssignmentType.QUIZ_TEST, quizId))
                .thenReturn(List.of(assignment));
        when(assignmentSubmissionRepository.findByAssignmentId(assignmentId))
                .thenReturn(List.of(submission));
        when(quizSessionRepository.findBySessionIdInAndDeletedAtIsNull(java.util.Set.of(quizSessionId)))
                .thenReturn(List.of(quizSession));
        when(chatSessionRepository.findBySessionIdInAndDeletedAtIsNull(java.util.Set.of(chatSessionId)))
                .thenReturn(List.of(chatSession));

        helper.softDeleteAssignmentsByTypeAndTarget(AssignmentType.QUIZ_TEST, quizId, now);

        assertThat(assignment.getStatus()).isEqualTo(AssignmentStatus.CANCELLED);
        assertThat(assignment.getDeletedAt()).isEqualTo(now);
        assertThat(quizSession.getDeletedAt()).isEqualTo(now);
        assertThat(detail.getDeletedAt()).isEqualTo(now);
        assertThat(chatSession.getDeletedAt()).isEqualTo(now);
        assertThat(msg.getDeletedAt()).isEqualTo(now);
        verify(assignmentRepository).saveAll(List.of(assignment));
        verify(quizSessionRepository).saveAll(List.of(quizSession));
        verify(chatSessionRepository).saveAll(List.of(chatSession));
    }

    @Test
    void softDeleteAndRestoreQuizSessions_onlyRestoresMatchingTimestamp() {
        UUID quizId = UUID.randomUUID();
        LocalDateTime trashedAt = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        LocalDateTime earlierDeletedAt = trashedAt.minusDays(1);

        QuizAnswerDetail cascadedDetail = new QuizAnswerDetail();
        QuizAnswerDetail earlierDetail = new QuizAnswerDetail();
        earlierDetail.setDeletedAt(earlierDeletedAt);

        QuizSession session = QuizSession.builder()
                .sessionId(UUID.randomUUID())
                .answerDetails(List.of(cascadedDetail, earlierDetail))
                .build();

        when(quizSessionRepository.findByQuiz_QuizIdAndDeletedAtIsNull(quizId))
                .thenReturn(List.of(session));

        helper.softDeleteQuizSessions(quizId, trashedAt);

        assertThat(session.getDeletedAt()).isEqualTo(trashedAt);
        assertThat(cascadedDetail.getDeletedAt()).isEqualTo(trashedAt);
        assertThat(earlierDetail.getDeletedAt()).isEqualTo(earlierDeletedAt);

        when(quizSessionRepository.findByQuiz_QuizIdAndDeletedAt(quizId, trashedAt))
                .thenReturn(List.of(session));

        helper.restoreQuizSessions(quizId, trashedAt);

        assertThat(session.getDeletedAt()).isNull();
        assertThat(cascadedDetail.getDeletedAt()).isNull();
        assertThat(earlierDetail.getDeletedAt()).isEqualTo(earlierDeletedAt);
    }
}
