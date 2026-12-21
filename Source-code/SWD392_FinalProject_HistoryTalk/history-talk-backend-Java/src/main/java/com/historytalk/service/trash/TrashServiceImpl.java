package com.historytalk.service.trash;

import com.historytalk.dto.trash.BulkTrashActionResponse;
import com.historytalk.dto.trash.TrashItemResponse;
import com.historytalk.entity.character.Character;
import com.historytalk.entity.document.Document;
import com.historytalk.entity.enums.ContentStatus;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.quiz.Quiz;
import com.historytalk.repository.CharacterRepository;
import com.historytalk.repository.ChatSessionRepository;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.QuizRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

@Service
@RequiredArgsConstructor
public class TrashServiceImpl implements TrashService {

    private static final String RESTORED = "RESTORED";
    private static final String HARD_DELETED = "HARD_DELETED";
    private static final String NOT_FOUND = "NOT_FOUND";
    private static final String NOT_TRASHED = "NOT_TRASHED";
    private static final String TITLE_CONFLICT = "TITLE_CONFLICT";

    private final CharacterRepository characterRepository;
    private final HistoricalContextRepository contextRepository;
    private final QuizRepository quizRepository;
    private final DocumentRepository documentRepository;
    private final ChatSessionRepository chatSessionRepository;
    private final com.historytalk.service.document.SupabaseDocumentStorageService supabaseDocumentStorageService;
    private final com.historytalk.service.chat.AiServiceClient aiServiceClient;
    private final com.historytalk.service.historicalContext.ContextCascadeRestorer contextCascadeRestorer;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.service.common.CascadeSoftDeleteHelper cascadeSoftDeleteHelper;

    @Override
    @Transactional(readOnly = true)
    public List<TrashItemResponse> getDeletedCharacters() {
        return characterRepository.findAllDeleted().stream()
                .map(c -> trashItem(c.getCharacterId(), "CHARACTER", c.getName(), c.getDeletedAt()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TrashItemResponse> getDeletedContexts() {
        return contextRepository.findAllDeleted().stream()
                .map(c -> trashItem(c.getContextId(), "HISTORICAL_CONTEXT", c.getName(), c.getDeletedAt()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TrashItemResponse> getDeletedQuizzes() {
        return quizRepository.findAllDeleted().stream()
                .map(q -> trashItem(q.getQuizId(), "QUIZ", q.getTitle(), q.getDeletedAt()))
                .toList();
    }

    @Override
    @Transactional
    public BulkTrashActionResponse restoreCharacters(List<String> ids) {
        return apply(ids, id -> characterRepository.findById(id)
                .filter(character -> character.getSchool() == null)
                .map(character -> {
                    if (character.getDeletedAt() == null) {
                        return result(id, NOT_TRASHED, "Nhân vật không nằm trong thùng rác");
                    }
                    java.time.LocalDateTime deletedAt = character.getDeletedAt();
                    character.setDeletedAt(null);
                    documentRepository.findByEntityIdAndEntityType(character.getCharacterId(), EntityType.CHARACTER)
                            .stream()
                            .filter(doc -> deletedAt.equals(doc.getDeletedAt()))
                            .forEach(doc -> doc.setDeletedAt(null));
                    chatSessionRepository.findByCharacter_CharacterIdAndDeletedAt(character.getCharacterId(), deletedAt)
                            .forEach(session -> {
                                session.setDeletedAt(null);
                                if (session.getMessages() != null) {
                                    session.getMessages().stream()
                                            .filter(m -> deletedAt.equals(m.getDeletedAt()))
                                            .forEach(m -> m.setDeletedAt(null));
                                }
                            });
                    if (cascadeSoftDeleteHelper != null) {
                        cascadeSoftDeleteHelper.restoreAssignmentsByTypeAndTarget(
                                com.historytalk.entity.enums.AssignmentType.AI_CHAT_ROLEPLAY,
                                character.getCharacterId(),
                                deletedAt);
                    }
                    return result(id, RESTORED, "Đã khôi phục nhân vật");
                })
                .orElseGet(() -> result(id, NOT_FOUND, "Không tìm thấy nhân vật")));
    }

    @Override
    @Transactional
    public BulkTrashActionResponse restoreContexts(List<String> ids) {
        return apply(ids, id -> contextRepository.findById(id)
                .filter(context -> context.getSchool() == null)
                .map(context -> {
                    if (context.getDeletedAt() == null) {
                        return result(id, NOT_TRASHED, "Bối cảnh lịch sử không nằm trong thùng rác");
                    }
                    contextRepository.lockGlobalNames();
                    if (contextRepository.existsByNameIgnoreCaseAndSchoolIsNullAndDeletedAtIsNullAndContextIdNot(
                            com.historytalk.utils.ContentNames.clean(context.getName()), id)) {
                        return result(id, TITLE_CONFLICT, "Đã tồn tại bối cảnh lịch sử cùng tên '" + context.getName()
                                + "'. Vui lòng đổi tên bối cảnh đang hoạt động rồi khôi phục lại.");
                    }
                    java.time.LocalDateTime deletedAt = context.getDeletedAt();
                    context.setDeletedAt(null);
                    documentRepository.findByEntityIdAndEntityType(context.getContextId(), EntityType.CONTEXT)
                            .forEach(doc -> doc.setDeletedAt(null));
                    List<String> skippedQuizTitles =
                            contextCascadeRestorer.restoreChildren(context.getContextId(), deletedAt);
                    if (!skippedQuizTitles.isEmpty()) {
                        return result(id, RESTORED, "Đã khôi phục bối cảnh lịch sử. Các quiz sau vẫn nằm trong thùng rác"
                                + " vì đã có quiz khác cùng tiêu đề: " + String.join(", ", skippedQuizTitles)
                                + ". Vui lòng đổi tiêu đề quiz đang hoạt động rồi khôi phục lại.");
                    }
                    return result(id, RESTORED, "Đã khôi phục bối cảnh lịch sử");
                })
                .orElseGet(() -> result(id, NOT_FOUND, "Không tìm thấy bối cảnh lịch sử")));
    }

    @Override
    @Transactional
    public BulkTrashActionResponse restoreQuizzes(List<String> ids) {
        return apply(ids, id -> quizRepository.findById(id)
                .filter(this::isGlobalQuiz)
                .map(quiz -> {
                    if (quiz.getDeletedAt() == null) {
                        return result(id, NOT_TRASHED, "Quiz không nằm trong thùng rác");
                    }
                    if (hasActiveTitleConflict(quiz)) {
                        return result(id, TITLE_CONFLICT, "Đã tồn tại quiz cùng tiêu đề '" + quiz.getTitle()
                                + "'. Vui lòng đổi tiêu đề quiz đang hoạt động rồi khôi phục lại.");
                    }
                    java.time.LocalDateTime deletedAt = quiz.getDeletedAt();
                    quiz.setDeletedAt(null);
                    if (cascadeSoftDeleteHelper != null) {
                        cascadeSoftDeleteHelper.restoreQuizSessions(quiz.getQuizId(), deletedAt);
                        cascadeSoftDeleteHelper.restoreAssignmentsByTypeAndTarget(
                                com.historytalk.entity.enums.AssignmentType.QUIZ_TEST,
                                quiz.getQuizId(),
                                deletedAt);
                    }
                    return result(id, RESTORED, "Đã khôi phục quiz");
                })
                .orElseGet(() -> result(id, NOT_FOUND, "Không tìm thấy quiz")));
    }

    @Override
    @Transactional
    public BulkTrashActionResponse hardDeleteCharacters(List<String> ids) {
        return apply(ids, id -> characterRepository.findById(id)
                .filter(character -> character.getSchool() == null)
                .map(character -> {
                    if (character.getDeletedAt() == null) {
                        return result(id, NOT_TRASHED, "Nhân vật không nằm trong thùng rác");
                    }
                    hardDeleteCharacter(character);
                    return result(id, HARD_DELETED, "Đã xóa vĩnh viễn nhân vật");
                })
                .orElseGet(() -> result(id, NOT_FOUND, "Không tìm thấy nhân vật")));
    }

    @Override
    @Transactional
    public BulkTrashActionResponse hardDeleteContexts(List<String> ids) {
        return apply(ids, id -> contextRepository.findById(id)
                .filter(context -> context.getSchool() == null)
                .map(context -> {
                    if (context.getDeletedAt() == null) {
                        return result(id, NOT_TRASHED, "Bối cảnh lịch sử không nằm trong thùng rác");
                    }
                    hardDeleteContext(context);
                    return result(id, HARD_DELETED, "Đã xóa vĩnh viễn bối cảnh lịch sử");
                })
                .orElseGet(() -> result(id, NOT_FOUND, "Không tìm thấy bối cảnh lịch sử")));
    }

    @Override
    @Transactional
    public BulkTrashActionResponse hardDeleteQuizzes(List<String> ids) {
        return apply(ids, id -> quizRepository.findById(id)
                .filter(this::isGlobalQuiz)
                .map(quiz -> {
                    if (quiz.getDeletedAt() == null) {
                        return result(id, NOT_TRASHED, "Quiz không nằm trong thùng rác");
                    }
                    quizRepository.delete(quiz);
                    return result(id, HARD_DELETED, "Đã xóa vĩnh viễn quiz");
                })
                .orElseGet(() -> result(id, NOT_FOUND, "Không tìm thấy quiz")));
    }

    private boolean isGlobalQuiz(Quiz quiz) {
        return quiz != null && (quiz.getHistoricalContext() == null || quiz.getHistoricalContext().getSchool() == null);
    }

    private void hardDeleteCharacter(Character character) {
        documentRepository.findByEntityIdAndEntityType(character.getCharacterId(), EntityType.CHARACTER)
                .forEach(doc -> {
                    supabaseDocumentStorageService.deleteDocumentStorageAssets(doc.getFileUrl(), doc.getContent());
                    aiServiceClient.deleteDocumentAsync(doc.getDocId().toString());
                    documentRepository.delete(doc);
                });
        supabaseDocumentStorageService.safeDeleteStorageObject(character.getImageUrl());
        chatSessionRepository.findByCharacterCharacterId(character.getCharacterId())
                .forEach(chatSessionRepository::delete);
        character.getHistoricalContexts().clear();
        characterRepository.delete(character);
    }

    private void hardDeleteContext(HistoricalContext context) {
        documentRepository.findByEntityIdAndEntityType(context.getContextId(), EntityType.CONTEXT)
                .forEach(doc -> {
                    supabaseDocumentStorageService.deleteDocumentStorageAssets(doc.getFileUrl(), doc.getContent());
                    aiServiceClient.deleteDocumentAsync(doc.getDocId().toString());
                    documentRepository.delete(doc);
                });
        supabaseDocumentStorageService.safeDeleteStorageObject(context.getImageUrl());
        chatSessionRepository.findByHistoricalContextContextId(context.getContextId())
                .forEach(chatSessionRepository::delete);
        context.getCharacters().clear();
        contextRepository.delete(context);
    }

    private boolean hasActiveTitleConflict(Quiz quiz) {
        HistoricalContext context = quiz.getHistoricalContext();
        UUID schoolId = (context != null && context.getSchool() != null) ? context.getSchool().getId() : null;
        return quizRepository.existsActiveByTitleInScopeAndQuizIdNot(quiz.getTitle(), schoolId, quiz.getQuizId());
    }

    private TrashItemResponse trashItem(UUID id, String type, String title, java.time.LocalDateTime deletedAt) {
        return TrashItemResponse.builder()
                .id(id.toString())
                .type(type)
                .title(title)
                .status(ContentStatus.INACTIVE)
                .deletedAt(deletedAt)
                .build();
    }

    private BulkTrashActionResponse apply(
            List<String> rawIds,
            Function<UUID, BulkTrashActionResponse.ItemResult> action) {
        List<UUID> ids = normalizeIds(rawIds);
        List<BulkTrashActionResponse.ItemResult> results = new ArrayList<>();
        for (UUID id : ids) {
            results.add(action.apply(id));
        }
        long succeeded = results.stream()
                .filter(r -> RESTORED.equals(r.getStatus()) || HARD_DELETED.equals(r.getStatus()))
                .count();
        return BulkTrashActionResponse.builder()
                .requested(ids.size())
                .succeeded((int) succeeded)
                .results(results)
                .build();
    }

    private List<UUID> normalizeIds(List<String> rawIds) {
        return rawIds == null ? List.of() : rawIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .map(String::trim)
                .map(UUID::fromString)
                .collect(java.util.stream.Collectors.collectingAndThen(
                        java.util.stream.Collectors.toCollection(LinkedHashSet::new),
                        List::copyOf));
    }

    private BulkTrashActionResponse.ItemResult result(UUID id, String status, String message) {
        return BulkTrashActionResponse.ItemResult.builder()
                .id(id.toString())
                .status(status)
                .message(message)
                .build();
    }
}
