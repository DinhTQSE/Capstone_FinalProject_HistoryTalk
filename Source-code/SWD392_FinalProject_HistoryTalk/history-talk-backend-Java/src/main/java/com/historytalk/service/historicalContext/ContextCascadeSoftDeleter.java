package com.historytalk.service.historicalContext;

import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.repository.ChatSessionRepository;
import com.historytalk.service.map.MapPinService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * Soft-deletes the children of a context (chat sessions and messages, quizzes, map pins) with the context's own
 * deletedAt, so {@link ContextCascadeRestorer} can bring back exactly these rows on restore (BUS-SPEC §2.9).
 * Used by both the global context soft delete ({@code HistoricalContextServiceImpl.softDeleteContext}) and the
 * teacher local-context delete ({@code LocalContentServiceImpl.deleteLocalContext}).
 * Documents are not handled here: only the global soft delete trashes them.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ContextCascadeSoftDeleter {

    private final ChatSessionRepository chatSessionRepository;
    private final MapPinService mapPinService;

    /** @param deletedAt the context's deletedAt, already truncated to microseconds */
    @Transactional
    public void softDeleteChildren(HistoricalContext context, LocalDateTime deletedAt) {
        // Only live children get the context's stamp: rows deleted on their own keep their older deletedAt,
        // so restoring the context (exact-timestamp match in ContextCascadeRestorer) leaves them deleted
        chatSessionRepository.findByHistoricalContextContextId(context.getContextId()).stream()
            .filter(session -> session.getDeletedAt() == null)
            .forEach(session -> {
                session.setDeletedAt(deletedAt);
                if (session.getMessages() != null) {
                    session.getMessages().stream()
                        .filter(msg -> msg.getDeletedAt() == null)
                        .forEach(msg -> msg.setDeletedAt(deletedAt));
                }
            });

        // Cascade to Quizzes
        if (context.getQuizzes() != null) {
            context.getQuizzes().stream()
                // Questions live in the bank and may be shared by other quizzes, so only the quiz is soft-deleted
                .filter(quiz -> quiz.getDeletedAt() == null)
                .forEach(quiz -> quiz.setDeletedAt(deletedAt));
        }

        // Cascade to Map Pins (admin + user pins for this context)
        mapPinService.softDeleteAllPinsForContext(context.getContextId().toString(), deletedAt);

        log.info("Cascade soft-deleted children of contextId={}", context.getContextId());
    }
}
