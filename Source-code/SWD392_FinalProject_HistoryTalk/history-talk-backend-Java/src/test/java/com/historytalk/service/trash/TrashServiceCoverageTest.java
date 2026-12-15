package com.historytalk.service.trash;

import com.historytalk.dto.trash.BulkTrashActionResponse;
import com.historytalk.dto.trash.TrashItemResponse;
import com.historytalk.entity.character.Character;
import com.historytalk.entity.chat.ChatSession;
import com.historytalk.entity.chat.Message;
import com.historytalk.entity.document.Document;
import com.historytalk.entity.enums.AssignmentType;
import com.historytalk.entity.enums.ContentStatus;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.entity.school.School;
import com.historytalk.repository.CharacterRepository;
import com.historytalk.repository.ChatSessionRepository;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.QuizRepository;
import com.historytalk.service.chat.AiServiceClient;
import com.historytalk.service.common.CascadeSoftDeleteHelper;
import com.historytalk.service.document.SupabaseDocumentStorageService;
import com.historytalk.service.historicalContext.ContextCascadeRestorer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TrashServiceCoverageTest {

    @Mock
    private CharacterRepository characterRepository;

    @Mock
    private HistoricalContextRepository contextRepository;

    @Mock
    private QuizRepository quizRepository;

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private ChatSessionRepository chatSessionRepository;

    @Mock
    private SupabaseDocumentStorageService supabaseDocumentStorageService;

    @Mock
    private AiServiceClient aiServiceClient;

    @Mock
    private ContextCascadeRestorer contextCascadeRestorer;

    @Mock
    private CascadeSoftDeleteHelper cascadeSoftDeleteHelper;

    @InjectMocks
    private TrashServiceImpl trashService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(trashService, "cascadeSoftDeleteHelper", cascadeSoftDeleteHelper);
    }

    // ── List Deleted Items ───────────────────────────────────────────────────

    @Test
    void getDeletedCharacters_mapsAllToTrashItems() {
        UUID id = UUID.randomUUID();
        LocalDateTime deletedAt = LocalDateTime.now(ZoneOffset.UTC);
        Character character = Character.builder()
                .characterId(id)
                .name("Ly Thuong Kiet")
                .deletedAt(deletedAt)
                .build();
        when(characterRepository.findAllDeleted()).thenReturn(List.of(character));

        List<TrashItemResponse> result = trashService.getDeletedCharacters();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo(id.toString());
        assertThat(result.get(0).getType()).isEqualTo("CHARACTER");
        assertThat(result.get(0).getTitle()).isEqualTo("Ly Thuong Kiet");
        assertThat(result.get(0).getStatus()).isEqualTo(ContentStatus.INACTIVE);
        assertThat(result.get(0).getDeletedAt()).isEqualTo(deletedAt);
    }

    @Test
    void getDeletedContexts_mapsAllToTrashItems() {
        UUID id = UUID.randomUUID();
        LocalDateTime deletedAt = LocalDateTime.now(ZoneOffset.UTC);
        HistoricalContext context = HistoricalContext.builder()
                .contextId(id)
                .name("Chien thang Nhu Nguyet")
                .deletedAt(deletedAt)
                .build();
        when(contextRepository.findAllDeleted()).thenReturn(List.of(context));

        List<TrashItemResponse> result = trashService.getDeletedContexts();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo(id.toString());
        assertThat(result.get(0).getType()).isEqualTo("HISTORICAL_CONTEXT");
        assertThat(result.get(0).getTitle()).isEqualTo("Chien thang Nhu Nguyet");
        assertThat(result.get(0).getStatus()).isEqualTo(ContentStatus.INACTIVE);
    }

    @Test
    void getDeletedQuizzes_mapsAllToTrashItems() {
        UUID id = UUID.randomUUID();
        LocalDateTime deletedAt = LocalDateTime.now(ZoneOffset.UTC);
        Quiz quiz = Quiz.builder()
                .quizId(id)
                .title("Quiz Nha Ly")
                .deletedAt(deletedAt)
                .build();
        when(quizRepository.findAllDeleted()).thenReturn(List.of(quiz));

        List<TrashItemResponse> result = trashService.getDeletedQuizzes();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo(id.toString());
        assertThat(result.get(0).getType()).isEqualTo("QUIZ");
        assertThat(result.get(0).getTitle()).isEqualTo("Quiz Nha Ly");
        assertThat(result.get(0).getStatus()).isEqualTo(ContentStatus.INACTIVE);
    }

    // ── normalizeIds edge cases ──────────────────────────────────────────────

    @Test
    void restoreCharacters_nullAndBlankAndDuplicateIds() {
        BulkTrashActionResponse nullRes = trashService.restoreCharacters(null);
        assertThat(nullRes.getRequested()).isZero();
        assertThat(nullRes.getSucceeded()).isZero();
        assertThat(nullRes.getResults()).isEmpty();

        UUID missingId = UUID.randomUUID();
        when(characterRepository.findById(missingId)).thenReturn(Optional.empty());

        BulkTrashActionResponse res = trashService.restoreCharacters(
                Arrays.asList(null, "   ", " " + missingId + " ", missingId.toString()));

        assertThat(res.getRequested()).isEqualTo(1);
        assertThat(res.getSucceeded()).isZero();
        assertThat(res.getResults().get(0).getStatus()).isEqualTo("NOT_FOUND");
    }

    // ── restoreCharacters ────────────────────────────────────────────────────

    @Test
    void restoreCharacters_restoresMatchingDocsSessionsMessagesAndAssignments() {
        UUID charId = UUID.randomUUID();
        LocalDateTime deletedAt = LocalDateTime.of(2026, 10, 1, 12, 0, 0);
        LocalDateTime otherTime = deletedAt.minusDays(1);

        Character character = Character.builder()
                .characterId(charId)
                .name("Quang Trung")
                .deletedAt(deletedAt)
                .build();

        Document matchingDoc = Document.builder().docId(UUID.randomUUID()).deletedAt(deletedAt).build();
        Document earlierDoc = Document.builder().docId(UUID.randomUUID()).deletedAt(otherTime).build();

        Message matchingMsg = Message.builder().messageId(UUID.randomUUID()).deletedAt(deletedAt).build();
        Message earlierMsg = Message.builder().messageId(UUID.randomUUID()).deletedAt(otherTime).build();

        ChatSession sessionWithMsgs = ChatSession.builder()
                .sessionId(UUID.randomUUID())
                .deletedAt(deletedAt)
                .messages(new ArrayList<>(List.of(matchingMsg, earlierMsg)))
                .build();
        ChatSession sessionNullMsgs = ChatSession.builder()
                .sessionId(UUID.randomUUID())
                .deletedAt(deletedAt)
                .messages(null)
                .build();

        when(characterRepository.findById(charId)).thenReturn(Optional.of(character));
        when(documentRepository.findByEntityIdAndEntityType(charId, EntityType.CHARACTER))
                .thenReturn(List.of(matchingDoc, earlierDoc));
        when(chatSessionRepository.findByCharacter_CharacterIdAndDeletedAt(charId, deletedAt))
                .thenReturn(List.of(sessionWithMsgs, sessionNullMsgs));

        BulkTrashActionResponse res = trashService.restoreCharacters(List.of(charId.toString()));

        assertThat(res.getSucceeded()).isEqualTo(1);
        assertThat(res.getResults().get(0).getStatus()).isEqualTo("RESTORED");
        assertThat(character.getDeletedAt()).isNull();
        assertThat(matchingDoc.getDeletedAt()).isNull();
        assertThat(earlierDoc.getDeletedAt()).isEqualTo(otherTime);
        assertThat(sessionWithMsgs.getDeletedAt()).isNull();
        assertThat(matchingMsg.getDeletedAt()).isNull();
        assertThat(earlierMsg.getDeletedAt()).isEqualTo(otherTime);
        assertThat(sessionNullMsgs.getDeletedAt()).isNull();
        verify(cascadeSoftDeleteHelper).restoreAssignmentsByTypeAndTarget(
                AssignmentType.AI_CHAT_ROLEPLAY, charId, deletedAt);
    }

    @Test
    void restoreCharacters_ignoresSchoolOwnedCharacter() {
        UUID charId = UUID.randomUUID();
        School school = School.builder().id(UUID.randomUUID()).name("THPT X").build();
        Character schoolChar = Character.builder()
                .characterId(charId)
                .school(school)
                .deletedAt(LocalDateTime.now(ZoneOffset.UTC))
                .build();
        when(characterRepository.findById(charId)).thenReturn(Optional.of(schoolChar));

        BulkTrashActionResponse res = trashService.restoreCharacters(List.of(charId.toString()));

        assertThat(res.getSucceeded()).isZero();
        assertThat(res.getResults().get(0).getStatus()).isEqualTo("NOT_FOUND");
        assertThat(schoolChar.getDeletedAt()).isNotNull();
    }

    // ── restoreContexts ──────────────────────────────────────────────────────

    @Test
    void restoreContexts_handlesNotFoundSchoolOwnedNotTrashedAndRestoredWithDocs() {
        UUID missingId = UUID.randomUUID();
        UUID schoolCtxId = UUID.randomUUID();
        UUID activeCtxId = UUID.randomUUID();
        UUID trashedCtxId = UUID.randomUUID();
        LocalDateTime deletedAt = LocalDateTime.now(ZoneOffset.UTC);

        HistoricalContext schoolCtx = HistoricalContext.builder()
                .contextId(schoolCtxId)
                .school(School.builder().id(UUID.randomUUID()).build())
                .deletedAt(deletedAt)
                .build();
        HistoricalContext activeCtx = HistoricalContext.builder()
                .contextId(activeCtxId)
                .deletedAt(null)
                .build();
        HistoricalContext trashedCtx = HistoricalContext.builder()
                .contextId(trashedCtxId)
                .deletedAt(deletedAt)
                .build();
        Document doc = Document.builder().docId(UUID.randomUUID()).deletedAt(deletedAt).build();

        when(contextRepository.findById(missingId)).thenReturn(Optional.empty());
        when(contextRepository.findById(schoolCtxId)).thenReturn(Optional.of(schoolCtx));
        when(contextRepository.findById(activeCtxId)).thenReturn(Optional.of(activeCtx));
        when(contextRepository.findById(trashedCtxId)).thenReturn(Optional.of(trashedCtx));
        when(documentRepository.findByEntityIdAndEntityType(trashedCtxId, EntityType.CONTEXT))
                .thenReturn(List.of(doc));
        when(contextCascadeRestorer.restoreChildren(trashedCtxId, deletedAt)).thenReturn(List.of());

        BulkTrashActionResponse res = trashService.restoreContexts(List.of(
                missingId.toString(),
                schoolCtxId.toString(),
                activeCtxId.toString(),
                trashedCtxId.toString()));

        assertThat(res.getRequested()).isEqualTo(4);
        assertThat(res.getSucceeded()).isEqualTo(1);
        assertThat(res.getResults().get(0).getStatus()).isEqualTo("NOT_FOUND");
        assertThat(res.getResults().get(1).getStatus()).isEqualTo("NOT_FOUND");
        assertThat(res.getResults().get(2).getStatus()).isEqualTo("NOT_TRASHED");
        assertThat(res.getResults().get(3).getStatus()).isEqualTo("RESTORED");
        assertThat(doc.getDeletedAt()).isNull();
    }

    // ── restoreQuizzes ───────────────────────────────────────────────────────

    @Test
    void restoreQuizzes_handlesNotFoundSchoolQuizNotTrashedAndGlobalRestoreWithCascade() {
        UUID missingId = UUID.randomUUID();
        UUID schoolQuizId = UUID.randomUUID();
        UUID activeQuizId = UUID.randomUUID();
        UUID trashedQuizId = UUID.randomUUID();
        LocalDateTime deletedAt = LocalDateTime.now(ZoneOffset.UTC);

        HistoricalContext schoolCtx = HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .school(School.builder().id(UUID.randomUUID()).build())
                .build();
        HistoricalContext globalCtx = HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .school(null)
                .build();

        Quiz schoolQuiz = Quiz.builder().quizId(schoolQuizId).historicalContext(schoolCtx).deletedAt(deletedAt).build();
        Quiz activeQuiz = Quiz.builder().quizId(activeQuizId).historicalContext(globalCtx).deletedAt(null).build();
        Quiz trashedQuiz = Quiz.builder().quizId(trashedQuizId).title("Global Quiz").historicalContext(globalCtx).deletedAt(deletedAt).build();

        when(quizRepository.findById(missingId)).thenReturn(Optional.empty());
        when(quizRepository.findById(schoolQuizId)).thenReturn(Optional.of(schoolQuiz));
        when(quizRepository.findById(activeQuizId)).thenReturn(Optional.of(activeQuiz));
        when(quizRepository.findById(trashedQuizId)).thenReturn(Optional.of(trashedQuiz));
        when(quizRepository.existsActiveByTitleInScopeAndQuizIdNot("Global Quiz", null, trashedQuizId)).thenReturn(false);

        BulkTrashActionResponse res = trashService.restoreQuizzes(List.of(
                missingId.toString(),
                schoolQuizId.toString(),
                activeQuizId.toString(),
                trashedQuizId.toString()));

        assertThat(res.getRequested()).isEqualTo(4);
        assertThat(res.getSucceeded()).isEqualTo(1);
        assertThat(res.getResults().get(0).getStatus()).isEqualTo("NOT_FOUND");
        assertThat(res.getResults().get(1).getStatus()).isEqualTo("NOT_FOUND");
        assertThat(res.getResults().get(2).getStatus()).isEqualTo("NOT_TRASHED");
        assertThat(res.getResults().get(3).getStatus()).isEqualTo("RESTORED");
        verify(cascadeSoftDeleteHelper).restoreQuizSessions(trashedQuizId, deletedAt);
        verify(cascadeSoftDeleteHelper).restoreAssignmentsByTypeAndTarget(AssignmentType.QUIZ_TEST, trashedQuizId, deletedAt);
    }

    // ── hardDeleteCharacters ─────────────────────────────────────────────────

    @Test
    void hardDeleteCharacters_cleansUpDocsStorageSessionsAndContexts() {
        UUID missingId = UUID.randomUUID();
        UUID activeId = UUID.randomUUID();
        UUID trashedId = UUID.randomUUID();
        UUID docId = UUID.randomUUID();

        Character activeChar = Character.builder().characterId(activeId).deletedAt(null).build();
        HistoricalContext linkedCtx = HistoricalContext.builder().contextId(UUID.randomUUID()).build();
        Character trashedChar = Character.builder()
                .characterId(trashedId)
                .name("Le Loi")
                .imageUrl("https://cdn/leloi.png")
                .deletedAt(LocalDateTime.now(ZoneOffset.UTC))
                .historicalContexts(new HashSet<>(Set.of(linkedCtx)))
                .build();

        Document doc = Document.builder()
                .docId(docId)
                .fileUrl("docs/file.pdf")
                .content("content")
                .build();
        ChatSession session = ChatSession.builder().sessionId(UUID.randomUUID()).build();

        when(characterRepository.findById(missingId)).thenReturn(Optional.empty());
        when(characterRepository.findById(activeId)).thenReturn(Optional.of(activeChar));
        when(characterRepository.findById(trashedId)).thenReturn(Optional.of(trashedChar));
        when(documentRepository.findByEntityIdAndEntityType(trashedId, EntityType.CHARACTER)).thenReturn(List.of(doc));
        when(chatSessionRepository.findByCharacterCharacterId(trashedId)).thenReturn(List.of(session));

        BulkTrashActionResponse res = trashService.hardDeleteCharacters(
                List.of(missingId.toString(), activeId.toString(), trashedId.toString()));

        assertThat(res.getRequested()).isEqualTo(3);
        assertThat(res.getSucceeded()).isEqualTo(1);
        assertThat(res.getResults().get(0).getStatus()).isEqualTo("NOT_FOUND");
        assertThat(res.getResults().get(1).getStatus()).isEqualTo("NOT_TRASHED");
        assertThat(res.getResults().get(2).getStatus()).isEqualTo("HARD_DELETED");

        verify(supabaseDocumentStorageService).deleteDocumentStorageAssets("docs/file.pdf", "content");
        verify(aiServiceClient).deleteDocumentAsync(docId.toString());
        verify(documentRepository).delete(doc);
        verify(supabaseDocumentStorageService).safeDeleteStorageObject("https://cdn/leloi.png");
        verify(chatSessionRepository).delete(session);
        assertThat(trashedChar.getHistoricalContexts()).isEmpty();
        verify(characterRepository).delete(trashedChar);
    }

    // ── hardDeleteContexts ───────────────────────────────────────────────────

    @Test
    void hardDeleteContexts_handlesMissingSchoolActiveAndCleansUpTrashedContext() {
        UUID missingId = UUID.randomUUID();
        UUID schoolId = UUID.randomUUID();
        UUID activeId = UUID.randomUUID();
        UUID trashedId = UUID.randomUUID();
        UUID docId = UUID.randomUUID();

        HistoricalContext schoolCtx = HistoricalContext.builder()
                .contextId(schoolId)
                .school(School.builder().id(UUID.randomUUID()).build())
                .deletedAt(LocalDateTime.now(ZoneOffset.UTC))
                .build();
        HistoricalContext activeCtx = HistoricalContext.builder().contextId(activeId).deletedAt(null).build();
        Character linkedChar = Character.builder().characterId(UUID.randomUUID()).build();
        HistoricalContext trashedCtx = HistoricalContext.builder()
                .contextId(trashedId)
                .name("Khoi nghia Lam Son")
                .imageUrl("https://cdn/lamson.png")
                .deletedAt(LocalDateTime.now(ZoneOffset.UTC))
                .characters(new HashSet<>(Set.of(linkedChar)))
                .build();

        Document doc = Document.builder().docId(docId).fileUrl("ctx/file.pdf").content("body").build();
        ChatSession session = ChatSession.builder().sessionId(UUID.randomUUID()).build();

        when(contextRepository.findById(missingId)).thenReturn(Optional.empty());
        when(contextRepository.findById(schoolId)).thenReturn(Optional.of(schoolCtx));
        when(contextRepository.findById(activeId)).thenReturn(Optional.of(activeCtx));
        when(contextRepository.findById(trashedId)).thenReturn(Optional.of(trashedCtx));
        when(documentRepository.findByEntityIdAndEntityType(trashedId, EntityType.CONTEXT)).thenReturn(List.of(doc));
        when(chatSessionRepository.findByHistoricalContextContextId(trashedId)).thenReturn(List.of(session));

        BulkTrashActionResponse res = trashService.hardDeleteContexts(
                List.of(missingId.toString(), schoolId.toString(), activeId.toString(), trashedId.toString()));

        assertThat(res.getRequested()).isEqualTo(4);
        assertThat(res.getSucceeded()).isEqualTo(1);
        assertThat(res.getResults().get(0).getStatus()).isEqualTo("NOT_FOUND");
        assertThat(res.getResults().get(1).getStatus()).isEqualTo("NOT_FOUND");
        assertThat(res.getResults().get(2).getStatus()).isEqualTo("NOT_TRASHED");
        assertThat(res.getResults().get(3).getStatus()).isEqualTo("HARD_DELETED");

        verify(supabaseDocumentStorageService).deleteDocumentStorageAssets("ctx/file.pdf", "body");
        verify(aiServiceClient).deleteDocumentAsync(docId.toString());
        verify(documentRepository).delete(doc);
        verify(supabaseDocumentStorageService).safeDeleteStorageObject("https://cdn/lamson.png");
        verify(chatSessionRepository).delete(session);
        assertThat(trashedCtx.getCharacters()).isEmpty();
        verify(contextRepository).delete(trashedCtx);
    }

    // ── hardDeleteQuizzes ────────────────────────────────────────────────────

    @Test
    void hardDeleteQuizzes_handlesMissingSchoolActiveAndTrashedQuiz() {
        UUID missingId = UUID.randomUUID();
        UUID schoolQuizId = UUID.randomUUID();
        UUID activeQuizId = UUID.randomUUID();
        UUID trashedQuizId = UUID.randomUUID();

        HistoricalContext schoolCtx = HistoricalContext.builder()
                .contextId(UUID.randomUUID())
                .school(School.builder().id(UUID.randomUUID()).build())
                .build();
        Quiz schoolQuiz = Quiz.builder().quizId(schoolQuizId).historicalContext(schoolCtx).deletedAt(LocalDateTime.now(ZoneOffset.UTC)).build();
        Quiz activeQuiz = Quiz.builder().quizId(activeQuizId).deletedAt(null).build();
        Quiz trashedQuiz = Quiz.builder().quizId(trashedQuizId).deletedAt(LocalDateTime.now(ZoneOffset.UTC)).build();

        when(quizRepository.findById(missingId)).thenReturn(Optional.empty());
        when(quizRepository.findById(schoolQuizId)).thenReturn(Optional.of(schoolQuiz));
        when(quizRepository.findById(activeQuizId)).thenReturn(Optional.of(activeQuiz));
        when(quizRepository.findById(trashedQuizId)).thenReturn(Optional.of(trashedQuiz));

        BulkTrashActionResponse res = trashService.hardDeleteQuizzes(
                List.of(missingId.toString(), schoolQuizId.toString(), activeQuizId.toString(), trashedQuizId.toString()));

        assertThat(res.getRequested()).isEqualTo(4);
        assertThat(res.getSucceeded()).isEqualTo(1);
        assertThat(res.getResults().get(0).getStatus()).isEqualTo("NOT_FOUND");
        assertThat(res.getResults().get(1).getStatus()).isEqualTo("NOT_FOUND");
        assertThat(res.getResults().get(2).getStatus()).isEqualTo("NOT_TRASHED");
        assertThat(res.getResults().get(3).getStatus()).isEqualTo("HARD_DELETED");
        verify(quizRepository).delete(trashedQuiz);
        verify(quizRepository, never()).delete(activeQuiz);
    }
}
