package com.historytalk.service.historicalContext;

import com.historytalk.entity.chat.ChatSession;
import com.historytalk.entity.chat.Message;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.quiz.Question;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.repository.ChatSessionRepository;
import com.historytalk.service.map.MapPinService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ContextCascadeSoftDeleterTest {

    private static final LocalDateTime TS = LocalDateTime.of(2026, 11, 30, 9, 15, 0, 123_456_000);

    @Mock
    private ChatSessionRepository chatSessionRepository;

    @Mock
    private MapPinService mapPinService;

    @InjectMocks
    private ContextCascadeSoftDeleter softDeleter;

    @Test
    void softDeleteChildren_softDeletesQuizzesButKeepsQuestions() {
        Question question = Question.builder().questionId(UUID.randomUUID()).build();
        Quiz quiz = Quiz.builder()
                .quizId(UUID.randomUUID())
                .questions(new ArrayList<>(List.of(question)))
                .build();
        HistoricalContext context = context(new ArrayList<>(List.of(quiz)));

        softDeleter.softDeleteChildren(context, TS);

        assertThat(quiz.getDeletedAt()).isEqualTo(TS);
        assertThat(question.getDeletedAt()).isNull();
    }

    @Test
    void softDeleteChildren_stampsSessionsMessagesQuizzesAndPinsWithGivenTimestamp() {
        Quiz quiz = Quiz.builder().quizId(UUID.randomUUID()).build();
        Message msg = Message.builder().messageId(UUID.randomUUID()).build();
        ChatSession session = ChatSession.builder()
                .sessionId(UUID.randomUUID())
                .messages(new ArrayList<>(List.of(msg))).build();
        HistoricalContext context = context(new ArrayList<>(List.of(quiz)));
        when(chatSessionRepository.findByHistoricalContextContextId(context.getContextId()))
                .thenReturn(List.of(session));

        softDeleter.softDeleteChildren(context, TS);

        assertThat(quiz.getDeletedAt()).isEqualTo(TS);
        assertThat(session.getDeletedAt()).isEqualTo(TS);
        assertThat(msg.getDeletedAt()).isEqualTo(TS);
        verify(mapPinService).softDeleteAllPinsForContext(context.getContextId().toString(), TS);
    }

    @Test
    void softDeleteChildren_keepsTimestampOfChildrenDeletedEarlier() {
        LocalDateTime earlier = LocalDateTime.of(2026, 1, 1, 8, 0);
        Quiz trashedQuiz = Quiz.builder().quizId(UUID.randomUUID()).deletedAt(earlier).build();
        Quiz liveQuiz = Quiz.builder().quizId(UUID.randomUUID()).build();
        Message oldMsg = Message.builder().messageId(UUID.randomUUID()).deletedAt(earlier).build();
        ChatSession userDeletedSession = ChatSession.builder()
                .sessionId(UUID.randomUUID()).deletedAt(earlier)
                .messages(new ArrayList<>(List.of(oldMsg))).build();
        Message liveMsg = Message.builder().messageId(UUID.randomUUID()).build();
        ChatSession liveSession = ChatSession.builder()
                .sessionId(UUID.randomUUID())
                .messages(new ArrayList<>(List.of(liveMsg))).build();
        HistoricalContext context = context(new ArrayList<>(List.of(trashedQuiz, liveQuiz)));
        when(chatSessionRepository.findByHistoricalContextContextId(context.getContextId()))
                .thenReturn(List.of(userDeletedSession, liveSession));

        softDeleter.softDeleteChildren(context, TS);

        assertThat(trashedQuiz.getDeletedAt()).isEqualTo(earlier);
        assertThat(userDeletedSession.getDeletedAt()).isEqualTo(earlier);
        assertThat(oldMsg.getDeletedAt()).isEqualTo(earlier);
        assertThat(liveQuiz.getDeletedAt()).isEqualTo(TS);
        assertThat(liveSession.getDeletedAt()).isEqualTo(TS);
        assertThat(liveMsg.getDeletedAt()).isEqualTo(TS);
    }

    private HistoricalContext context(List<Quiz> quizzes) {
        HistoricalContext context = HistoricalContext.builder().contextId(UUID.randomUUID()).build();
        context.setQuizzes(quizzes);
        return context;
    }
}
