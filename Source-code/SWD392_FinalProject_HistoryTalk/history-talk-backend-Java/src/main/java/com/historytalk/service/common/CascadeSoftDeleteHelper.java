package com.historytalk.service.common;

import com.historytalk.entity.assignment.Assignment;
import com.historytalk.entity.assignment.AssignmentSubmission;
import com.historytalk.entity.chat.ChatSession;
import com.historytalk.entity.enums.AssignmentStatus;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.quiz.QuizSession;
import com.historytalk.repository.ChatSessionRepository;
import com.historytalk.repository.QuizSessionRepository;
import com.historytalk.repository.assignment.AssignmentRepository;
import com.historytalk.repository.assignment.AssignmentSubmissionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Shared helper for cascade soft-deleting and restoring child entities (assignments, quiz sessions,
 * chat sessions) using a unified microsecond-precision {@code deletedAt} timestamp.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CascadeSoftDeleteHelper {

    public static final List<AssignmentType> CONTEXT_ASSIGNMENT_TYPES = List.of(
            AssignmentType.CONTEXT_READING,
            AssignmentType.BATTLE_MAP_MEMORY,
            AssignmentType.VISUAL_NOVEL_READING
    );

    private final AssignmentRepository assignmentRepository;
    private final AssignmentSubmissionRepository assignmentSubmissionRepository;
    private final QuizSessionRepository quizSessionRepository;
    private final ChatSessionRepository chatSessionRepository;

    @Transactional
    public void softDeleteAssignmentAndChildren(Assignment assignment, LocalDateTime deletedAt) {
        if (assignment == null || deletedAt == null) {
            return;
        }
        assignment.setStatus(AssignmentStatus.CANCELLED);
        assignment.setDeletedAt(deletedAt);
        assignmentRepository.save(assignment);
        softDeleteSubmissionSessions(List.of(assignment.getId()), deletedAt);
    }

    @Transactional
    public void softDeleteAssignmentsByTypeAndTarget(AssignmentType type, UUID targetId, LocalDateTime deletedAt) {
        if (type == null || targetId == null || deletedAt == null) {
            return;
        }
        softDeleteAssignments(
                assignmentRepository.findByAssignmentTypeAndTargetIdAndDeletedAtIsNull(type, targetId),
                deletedAt
        );
    }

    @Transactional
    public void softDeleteAssignmentsByTypesAndTarget(
            Collection<AssignmentType> types, UUID targetId, LocalDateTime deletedAt) {
        if (types == null || types.isEmpty() || targetId == null || deletedAt == null) {
            return;
        }
        softDeleteAssignments(
                assignmentRepository.findByAssignmentTypeInAndTargetIdAndDeletedAtIsNull(types, targetId),
                deletedAt
        );
    }

    @Transactional
    public void softDeleteAssignmentsByClassroom(UUID classroomId, LocalDateTime deletedAt) {
        if (classroomId == null || deletedAt == null) {
            return;
        }
        softDeleteAssignments(
                assignmentRepository.findByClassroomIdAndDeletedAtIsNull(classroomId),
                deletedAt
        );
    }

    @Transactional
    public void softDeleteQuizSessions(UUID quizId, LocalDateTime deletedAt) {
        if (quizId == null || deletedAt == null) {
            return;
        }
        List<QuizSession> sessions = quizSessionRepository.findByQuiz_QuizIdAndDeletedAtIsNull(quizId);
        if (sessions.isEmpty()) {
            return;
        }
        softDeleteQuizSessionEntities(sessions, deletedAt);
        log.info("Cascade soft-deleted {} quiz sessions for quizId={}", sessions.size(), quizId);
    }

    @Transactional
    public void restoreQuizSessions(UUID quizId, LocalDateTime deletedAt) {
        if (quizId == null || deletedAt == null) {
            return;
        }
        List<QuizSession> sessions = quizSessionRepository.findByQuiz_QuizIdAndDeletedAt(quizId, deletedAt);
        if (sessions.isEmpty()) {
            return;
        }
        restoreQuizSessionEntities(sessions, deletedAt);
        log.info("Cascade restored {} quiz sessions for quizId={}", sessions.size(), quizId);
    }

    @Transactional
    public void restoreAssignmentsByTypeAndTarget(AssignmentType type, UUID targetId, LocalDateTime deletedAt) {
        if (type == null || targetId == null || deletedAt == null) {
            return;
        }
        restoreAssignments(
                assignmentRepository.findByAssignmentTypeAndTargetIdAndDeletedAt(type, targetId, deletedAt),
                deletedAt
        );
    }

    @Transactional
    public void restoreAssignmentsByTypesAndTarget(
            Collection<AssignmentType> types, UUID targetId, LocalDateTime deletedAt) {
        if (types == null || types.isEmpty() || targetId == null || deletedAt == null) {
            return;
        }
        restoreAssignments(
                assignmentRepository.findByAssignmentTypeInAndTargetIdAndDeletedAt(types, targetId, deletedAt),
                deletedAt
        );
    }

    private void softDeleteAssignments(List<Assignment> assignments, LocalDateTime deletedAt) {
        if (assignments == null || assignments.isEmpty()) {
            return;
        }
        assignments.forEach(a -> {
            a.setStatus(AssignmentStatus.CANCELLED);
            a.setDeletedAt(deletedAt);
        });
        assignmentRepository.saveAll(assignments);
        softDeleteSubmissionSessions(assignments.stream().map(Assignment::getId).toList(), deletedAt);
        log.info("Cascade soft-deleted {} assignments at {}", assignments.size(), deletedAt);
    }

    private void restoreAssignments(List<Assignment> assignments, LocalDateTime deletedAt) {
        if (assignments == null || assignments.isEmpty()) {
            return;
        }
        assignments.forEach(a -> {
            a.setDeletedAt(null);
            if (a.getStatus() == AssignmentStatus.CANCELLED) {
                a.setStatus(AssignmentStatus.ACTIVE);
            }
        });
        assignmentRepository.saveAll(assignments);
        restoreSubmissionSessions(assignments.stream().map(Assignment::getId).toList(), deletedAt);
        log.info("Cascade restored {} assignments from {}", assignments.size(), deletedAt);
    }

    private void softDeleteSubmissionSessions(Collection<UUID> assignmentIds, LocalDateTime deletedAt) {
        SessionIds ids = collectSessionIds(assignmentIds);
        if (!ids.quizSessionIds.isEmpty()) {
            List<QuizSession> quizSessions = quizSessionRepository.findBySessionIdInAndDeletedAtIsNull(ids.quizSessionIds);
            if (!quizSessions.isEmpty()) {
                softDeleteQuizSessionEntities(quizSessions, deletedAt);
            }
        }
        if (!ids.chatSessionIds.isEmpty()) {
            List<ChatSession> chatSessions = chatSessionRepository.findBySessionIdInAndDeletedAtIsNull(ids.chatSessionIds);
            if (!chatSessions.isEmpty()) {
                chatSessions.forEach(cs -> {
                    cs.setDeletedAt(deletedAt);
                    if (cs.getMessages() != null) {
                        cs.getMessages().stream()
                                .filter(m -> m.getDeletedAt() == null)
                                .forEach(m -> m.setDeletedAt(deletedAt));
                    }
                });
                chatSessionRepository.saveAll(chatSessions);
            }
        }
    }

    private void restoreSubmissionSessions(Collection<UUID> assignmentIds, LocalDateTime deletedAt) {
        SessionIds ids = collectSessionIds(assignmentIds);
        if (!ids.quizSessionIds.isEmpty()) {
            List<QuizSession> quizSessions = quizSessionRepository.findBySessionIdInAndDeletedAt(ids.quizSessionIds, deletedAt);
            if (!quizSessions.isEmpty()) {
                restoreQuizSessionEntities(quizSessions, deletedAt);
            }
        }
        if (!ids.chatSessionIds.isEmpty()) {
            List<ChatSession> chatSessions = chatSessionRepository.findBySessionIdInAndDeletedAt(ids.chatSessionIds, deletedAt);
            if (!chatSessions.isEmpty()) {
                chatSessions.forEach(cs -> {
                    cs.setDeletedAt(null);
                    if (cs.getMessages() != null) {
                        cs.getMessages().stream()
                                .filter(m -> deletedAt.equals(m.getDeletedAt()))
                                .forEach(m -> m.setDeletedAt(null));
                    }
                });
                chatSessionRepository.saveAll(chatSessions);
            }
        }
    }

    private SessionIds collectSessionIds(Collection<UUID> assignmentIds) {
        Set<UUID> quizSessionIds = new LinkedHashSet<>();
        Set<UUID> chatSessionIds = new LinkedHashSet<>();
        for (UUID assignmentId : assignmentIds) {
            List<AssignmentSubmission> submissions = assignmentSubmissionRepository.findByAssignmentId(assignmentId);
            if (submissions == null) {
                continue;
            }
            for (AssignmentSubmission sub : submissions) {
                if (sub.getQuizSession() != null && sub.getQuizSession().getSessionId() != null) {
                    quizSessionIds.add(sub.getQuizSession().getSessionId());
                }
                if (sub.getChatSessionId() != null) {
                    chatSessionIds.add(sub.getChatSessionId());
                }
                if (sub.getExamSessionId() != null) {
                    chatSessionIds.add(sub.getExamSessionId());
                }
            }
        }
        return new SessionIds(quizSessionIds, chatSessionIds);
    }

    private void softDeleteQuizSessionEntities(List<QuizSession> sessions, LocalDateTime deletedAt) {
        sessions.forEach(session -> {
            session.setDeletedAt(deletedAt);
            if (session.getAnswerDetails() != null) {
                session.getAnswerDetails().stream()
                        .filter(detail -> detail.getDeletedAt() == null)
                        .forEach(detail -> detail.setDeletedAt(deletedAt));
            }
        });
        quizSessionRepository.saveAll(sessions);
    }

    private void restoreQuizSessionEntities(List<QuizSession> sessions, LocalDateTime deletedAt) {
        sessions.forEach(session -> {
            session.setDeletedAt(null);
            if (session.getAnswerDetails() != null) {
                session.getAnswerDetails().stream()
                        .filter(detail -> deletedAt.equals(detail.getDeletedAt()))
                        .forEach(detail -> detail.setDeletedAt(null));
            }
        });
        quizSessionRepository.saveAll(sessions);
    }

    private record SessionIds(Set<UUID> quizSessionIds, Set<UUID> chatSessionIds) {
    }
}
