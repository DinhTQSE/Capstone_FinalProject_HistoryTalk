package com.historytalk.service.historicalContext;

import com.historytalk.entity.chat.ChatSession;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.repository.ChatSessionRepository;
import com.historytalk.repository.QuizRepository;
import com.historytalk.service.common.CascadeSoftDeleteHelper;
import com.historytalk.service.map.MapPinService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Undoes the children part of {@code HistoricalContextServiceImpl.softDeleteContext} when a context is
 * restored (BUS-SPEC §2.9 System Trash). The soft delete stamps every child with the context's own
 * deletedAt, so only rows carrying exactly that value are restored; children deleted on their own
 * earlier keep their older timestamp and stay deleted. Only deletedAt is touched: no token, quiz
 * session or XP data changes. A quiz whose title is already used by an active quiz in the same scope
 * stays in the trash so restoring never creates duplicate titles; its title is returned to the caller.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ContextCascadeRestorer {

    private final QuizRepository quizRepository;
    private final ChatSessionRepository chatSessionRepository;
    private final MapPinService mapPinService;

    @Autowired(required = false)
    private CascadeSoftDeleteHelper cascadeSoftDeleteHelper;

    @Transactional
    public List<String> restoreChildren(UUID contextId, LocalDateTime contextDeletedAt) {
        if (contextDeletedAt == null) {
            return List.of();
        }

        List<Quiz> quizzes = new ArrayList<>();
        List<String> skippedQuizTitles = new ArrayList<>();
        for (Quiz quiz : quizRepository.findByHistoricalContext_ContextIdAndDeletedAt(contextId, contextDeletedAt)) {
            if (hasActiveTitleConflict(quiz)) {
                skippedQuizTitles.add(quiz.getTitle());
                continue;
            }
            quiz.setDeletedAt(null);
            if (cascadeSoftDeleteHelper != null) {
                cascadeSoftDeleteHelper.restoreQuizSessions(quiz.getQuizId(), contextDeletedAt);
                cascadeSoftDeleteHelper.restoreAssignmentsByTypeAndTarget(
                        AssignmentType.QUIZ_TEST, quiz.getQuizId(), contextDeletedAt);
            }
            quizzes.add(quiz);
        }
        quizRepository.saveAll(quizzes);

        if (cascadeSoftDeleteHelper != null) {
            cascadeSoftDeleteHelper.restoreAssignmentsByTypesAndTarget(
                    CascadeSoftDeleteHelper.CONTEXT_ASSIGNMENT_TYPES, contextId, contextDeletedAt);
        }

        List<ChatSession> sessions = chatSessionRepository.findByHistoricalContext_ContextIdAndDeletedAt(
                contextId, contextDeletedAt);
        sessions.forEach(session -> {
            session.setDeletedAt(null);
            if (session.getMessages() != null) {
                session.getMessages().stream()
                        .filter(msg -> contextDeletedAt.equals(msg.getDeletedAt()))
                        .forEach(msg -> msg.setDeletedAt(null));
            }
        });
        chatSessionRepository.saveAll(sessions);

        mapPinService.restorePinsForContext(contextId.toString(), contextDeletedAt);

        log.info("Cascade restored {} quizzes and {} chat sessions for contextId={}, skipped {} quizzes with duplicate titles",
                quizzes.size(), sessions.size(), contextId, skippedQuizTitles.size());
        return skippedQuizTitles;
    }

    private boolean hasActiveTitleConflict(Quiz quiz) {
        HistoricalContext context = quiz.getHistoricalContext();
        UUID schoolId = (context != null && context.getSchool() != null) ? context.getSchool().getId() : null;
        return quizRepository.existsActiveByTitleInScopeAndQuizIdNot(quiz.getTitle(), schoolId, quiz.getQuizId());
    }
}
