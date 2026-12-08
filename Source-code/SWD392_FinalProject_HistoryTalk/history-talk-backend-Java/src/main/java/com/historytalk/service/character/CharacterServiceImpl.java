package com.historytalk.service.character;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.character.CharacterResponse;
import com.historytalk.dto.character.CreateCharacterRequest;
import com.historytalk.dto.character.UpdateCharacterRequest;
import com.historytalk.entity.character.Character;
import com.historytalk.entity.document.Document;
import com.historytalk.entity.enums.ContentStatus;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.EventEra;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.user.User;
import com.historytalk.exception.ForbiddenException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.CharacterRepository;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.security.ContentAccessPolicy;
import com.historytalk.utils.SecurityUtils;
import com.historytalk.service.speech.CharacterVoices;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.function.Predicate;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class CharacterServiceImpl implements CharacterService {

    private final CharacterRepository characterRepository;
    private final HistoricalContextRepository contextRepository;
    private final UserRepository userRepository;
    private final DocumentRepository documentRepository;
    private final ContentAccessPolicy contentAccessPolicy;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.service.common.CascadeSoftDeleteHelper cascadeSoftDeleteHelper;

    @Transactional(readOnly = true)
    public PaginatedResponse<CharacterResponse> getAllCharacters(String search, String eraStr, int page, int limit, String role) {
        log.info("Fetching characters - search: {}, era: {}, page: {}, limit: {}", search, eraStr, page, limit);
        EventEra era = null;
        if (eraStr != null && !eraStr.isBlank()) {
            try {
                era = EventEra.valueOf(eraStr.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new InvalidRequestException("Giá trị thời đại (era) không hợp lệ: " + eraStr);
            }
        }
        int pageSize = Math.min(limit, 20);
        Pageable pageable = PageRequest.of(Math.max(page - 1, 0), pageSize);
        boolean includeDraft = isStaffOrAdmin(role);
        boolean includeDeleted = false;
        Page<Character> result = characterRepository.findAllWithFilter(normalize(search), era, includeDraft, includeDeleted, pageable);
        List<CharacterResponse> content = mapCharactersBatch(result.getContent());
        return PaginatedResponse.<CharacterResponse>builder()
                .content(content)
                .totalElements(result.getTotalElements())
                .totalPages(result.getTotalPages())
                .currentPage(page)
                .pageSize(pageSize)
                .hasNext(result.hasNext())
                .hasPrevious(result.hasPrevious())
                .build();
    }

    @Transactional(readOnly = true)
    public CharacterResponse getCharacterById(String characterId, String role) {
        log.info("Fetching character with ID: {}", characterId);
        return mapToResponse(findVisibleCharacter(characterId, role));
    }

    @Override
    @Transactional(readOnly = true)
    public Character findVisibleCharacter(String characterId, String role) {
        Character character = characterRepository.findById(UUID.fromString(characterId))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy nhân vật với id: " + characterId));

        // Drafts, deleted rows and other schools' local characters are hidden (reported as not found)
        if (!contentAccessPolicy.canView(character, role)) {
            throw new ResourceNotFoundException("Không tìm thấy nhân vật với id: " + characterId);
        }

        return character;
    }

    @Transactional(readOnly = true)
    public List<CharacterResponse> getCharactersByContext(String contextId, String role) {
        log.info("Fetching characters for context: {}", contextId);

        HistoricalContext context = contextRepository.findById(UUID.fromString(contextId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId));

        if (!contentAccessPolicy.canView(context, role)) {
            throw new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId);
        }

        List<Character> filteredCharacters = characterRepository.findByContextIdOrderByNameAsc(UUID.fromString(contextId), true, false)
                .stream()
                .filter(c -> contentAccessPolicy.canView(c, role))
                .toList();
        return mapCharactersBatch(filteredCharacters);
    }

    @Transactional
    public CharacterResponse createCharacter(CreateCharacterRequest request, String userId) {
        log.info("Creating character: {} by user: {}", request.getName(), userId);

        if (characterRepository.existsByNameIgnoreCaseAndSchoolIsNull(request.getName())) {
            throw new InvalidRequestException("Tên nhân vật đã tồn tại");
        }

        Set<HistoricalContext> contexts = resolveContexts(request);

        User user = userRepository.findById(UUID.fromString(userId))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy người dùng với ID: " + userId));

        // Global characters are created by content staff only; teachers use /teacher/local-contents
        if (!isStaffOrAdmin(user.getRole() != null ? user.getRole().name() : null)) {
            throw new InvalidRequestException("Bạn không có quyền tạo nhân vật");
        }

        Character character = Character.builder()
                .name(request.getName())
                .title(request.getTitle())
                .background(request.getBackground())
                .imageUrl(request.getImageUrl())
                .modelUrl(request.getModelUrl())
                .personality(request.getPersonality())
                .voiceId(CharacterVoices.requireSupported(request.getVoiceId()))
                .selfPronoun(CharacterPronouns.normalize(request.getSelfPronoun()))
                .addressPronoun(CharacterPronouns.normalize(request.getAddressPronoun()))
                .bornYear(request.getBornYear())
                .bornMonth(request.getBornMonth())
                .bornDay(request.getBornDay())
                .isBornBc(request.getIsBornBc())
                .deathYear(request.getDeathYear())
                .deathMonth(request.getDeathMonth())
                .deathDay(request.getDeathDay())
                .isDeathBc(request.getIsDeathBc())
                .isPublished(!Boolean.TRUE.equals(request.getIsDraft() != null ? request.getIsDraft() : true))
                .historicalContexts(contexts)
                .createdBy(user)
                .build();

        Character saved = characterRepository.save(character);
        log.info("Character created with ID: {}", saved.getCharacterId());
        return mapToResponse(saved);
    }

    @Transactional
    public CharacterResponse updateCharacter(String characterId, UpdateCharacterRequest request,
                                              String userId, String userRole) {
        log.info("Updating character: {} by user: {}", characterId, userId);

        Character character = characterRepository.findById(UUID.fromString(characterId))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy nhân vật với id: " + characterId));

        if (!isStaffOrAdmin(userRole)) {
            throw new InvalidRequestException(
                    "Bạn không có quyền cập nhật nhân vật này");
        }
        if (character.getSchool() != null) {
            throw new ForbiddenException("Không thể chỉnh sửa nhân vật nội bộ của trường qua endpoint hệ thống");
        }

        if (request.getName() != null && !request.getName().isBlank()) {
            if (characterRepository.existsByNameIgnoreCaseAndSchoolIsNullAndCharacterIdNot(request.getName(), character.getCharacterId())) {
                throw new InvalidRequestException("Tên nhân vật đã tồn tại");
            }
            character.setName(request.getName());
        }
        if (request.getTitle() != null) {
            character.setTitle(request.getTitle());
        }
        if (request.getBackground() != null && !request.getBackground().isBlank()) {
            character.setBackground(request.getBackground());
        }
        if (request.getImageUrl() != null) {
            character.setImageUrl(request.getImageUrl());
        }
        if (request.getModelUrl() != null) {
            character.setModelUrl(request.getModelUrl());
        }
        if (request.getPersonality() != null) {
            character.setPersonality(request.getPersonality());
        }
        if (request.getVoiceId() != null) {
            character.setVoiceId(CharacterVoices.requireSupported(request.getVoiceId()));
        }
        if (request.getSelfPronoun() != null) {
            character.setSelfPronoun(CharacterPronouns.normalize(request.getSelfPronoun()));
        }
        if (request.getAddressPronoun() != null) {
            character.setAddressPronoun(CharacterPronouns.normalize(request.getAddressPronoun()));
        }
        if (request.getBornYear() != null) character.setBornYear(request.getBornYear());
        if (request.getBornMonth() != null) character.setBornMonth(request.getBornMonth());
        if (request.getBornDay() != null) character.setBornDay(request.getBornDay());
        if (request.getIsBornBc() != null) character.setIsBornBc(request.getIsBornBc());
        
        if (request.getDeathYear() != null) character.setDeathYear(request.getDeathYear());
        if (request.getDeathMonth() != null) character.setDeathMonth(request.getDeathMonth());
        if (request.getDeathDay() != null) character.setDeathDay(request.getDeathDay());
        if (request.getIsDeathBc() != null) character.setIsDeathBc(request.getIsDeathBc());
        if (request.getIsPublished() != null) {
            character.setIsPublished(request.getIsPublished());
        }

        Character updated = characterRepository.save(character);
        log.info("Character updated: {}", characterId);
        return mapToResponse(updated);
    }

    @Transactional
    public void deleteCharacter(String characterId, String userId, String userRole) {
        log.info("Deleting character: {} by user: {}", characterId, userId);

        Character character = characterRepository.findById(UUID.fromString(characterId))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy nhân vật với id: " + characterId));

        if (!isStaffOrAdmin(userRole)) {
            throw new InvalidRequestException(
                    "Bạn không có quyền xóa nhân vật này");
        }
        if (character.getSchool() != null) {
            throw new ForbiddenException("Không thể xóa nhân vật nội bộ của trường qua endpoint hệ thống");
        }

        characterRepository.delete(character);
        log.info("Character deleted: {}", characterId);
    }

    @Transactional
    public void softDeleteCharacter(String characterId, String userId, String userRole) {
        log.info("Soft deleting character: {} by user: {}", characterId, userId);

        Character character = characterRepository.findById(UUID.fromString(characterId))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy nhân vật với id: " + characterId));

        if (!isStaffOrAdmin(userRole)) {
            throw new InvalidRequestException(
                    "Bạn không có quyền xóa mềm nhân vật này");
        }
        if (character.getSchool() != null) {
            throw new ForbiddenException("Không thể xóa mềm nhân vật nội bộ của trường qua endpoint hệ thống");
        }

        java.time.LocalDateTime now = java.time.LocalDateTime.now(java.time.ZoneOffset.UTC)
                .truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        character.setDeletedAt(now);
        characterRepository.save(character);

        // Cascade soft-delete to documents
        documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(
                character.getCharacterId(), EntityType.CHARACTER, true)
            .stream()
            .filter(doc -> doc.getDeletedAt() == null)
            .forEach(doc -> doc.setDeletedAt(now));

        // Cascade soft-delete to chat sessions
        if (character.getChatSessions() != null) {
            character.getChatSessions().stream()
                .filter(session -> session.getDeletedAt() == null)
                .forEach(session -> {
                    session.setDeletedAt(now);
                    if (session.getMessages() != null) {
                        session.getMessages().stream()
                            .filter(msg -> msg.getDeletedAt() == null)
                            .forEach(msg -> msg.setDeletedAt(now));
                    }
                });
        }

        // Cascade soft-delete to AI_CHAT_ROLEPLAY assignments
        if (cascadeSoftDeleteHelper != null) {
            cascadeSoftDeleteHelper.softDeleteAssignmentsByTypeAndTarget(
                    com.historytalk.entity.enums.AssignmentType.AI_CHAT_ROLEPLAY,
                    character.getCharacterId(),
                    now);
        }
    }

    @Transactional(readOnly = true)
    public List<CharacterResponse> getDeletedCharacters() {
        return mapCharactersBatch(characterRepository.findAllDeleted());
    }

    @Transactional
    public void restoreCharacter(String characterId) {
        int updated = characterRepository.restoreById(UUID.fromString(characterId));
        if (updated == 0) {
            throw new ResourceNotFoundException("Không tìm thấy nhân vật với id: " + characterId);
        }
    }

    @Transactional
    public void permanentDeleteCharacter(String characterId) {
        UUID id = UUID.fromString(characterId);
        // use deleteById to leverage cascading FKs; if entity not found, DataAccessException will bubble
        characterRepository.deleteById(id);
    }

    @Transactional
    public void addContextToCharacter(String characterId, String contextId, String userId, String userRole) {
        log.info("Adding context {} to character {} by user {}", contextId, characterId, userId);

        if (!isStaffOrAdmin(userRole)) {
            throw new InvalidRequestException("Bạn không có quyền sửa đổi liên kết nhân vật - bối cảnh");
        }

        Character character = characterRepository.findById(UUID.fromString(characterId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân vật với id: " + characterId));

        HistoricalContext context = contextRepository.findById(UUID.fromString(contextId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId));

        if (character.getSchool() != null || context.getSchool() != null) {
            throw new ForbiddenException("Không thể gắn liên kết nội dung nội bộ của trường qua endpoint hệ thống");
        }

        if (character.getHistoricalContexts().contains(context)) {
            return;
        }

        character.getHistoricalContexts().add(context);
        characterRepository.save(character);
    }

    @Transactional
    public void removeContextFromCharacter(String characterId, String contextId, String userId, String userRole) {
        log.info("Removing context {} from character {} by user {}", contextId, characterId, userId);

        if (!isStaffOrAdmin(userRole)) {
            throw new InvalidRequestException("Bạn không có quyền sửa đổi liên kết nhân vật - bối cảnh");
        }

        Character character = characterRepository.findById(UUID.fromString(characterId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân vật với id: " + characterId));

        HistoricalContext context = contextRepository.findById(UUID.fromString(contextId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId));

        if (character.getSchool() != null || context.getSchool() != null) {
            throw new ForbiddenException("Không thể gỡ liên kết nội dung nội bộ của trường qua endpoint hệ thống");
        }

        if (!character.getHistoricalContexts().remove(context)) {
            throw new ResourceNotFoundException("Không tìm thấy liên kết giữa nhân vật và bối cảnh");
        }

        characterRepository.save(character);
    }

    @Transactional(readOnly = true)
    public List<CharacterResponse.ContextInfo> getContextsOfCharacter(String characterId, String role) {
        log.info("Getting contexts of character {}", characterId);

        Character character = findVisibleCharacter(characterId, role);

        return character.getHistoricalContexts().stream()
                .filter(ctx -> contentAccessPolicy.canView(ctx, role))
                .sorted(Comparator.comparing(HistoricalContext::getName, String.CASE_INSENSITIVE_ORDER))
                .map(hc -> CharacterResponse.ContextInfo.builder()
                        .contextId(hc.getContextId().toString())
                        .name(hc.getName())
                        .build())
                .toList();
    }

    private List<CharacterResponse> mapCharactersBatch(List<Character> characters) {
        if (characters.isEmpty()) {
            return List.of();
        }
        Predicate<HistoricalContext> visible = visibleContexts();
        Set<UUID> primaryContextIds = characters.stream()
                .map(c -> resolvePrimaryContext(c, visible))
                .filter(java.util.Objects::nonNull)
                .map(HistoricalContext::getContextId)
                .collect(Collectors.toSet());

        java.util.Map<UUID, List<Document>> docsByContextId = new java.util.HashMap<>();
        if (!primaryContextIds.isEmpty()) {
            for (Document doc : documentRepository.findByEntityIdInAndEntityTypeOrderByUploadDateDesc(
                    primaryContextIds, EntityType.CONTEXT, false)) {
                docsByContextId.computeIfAbsent(doc.getEntityId(), k -> new java.util.ArrayList<>()).add(doc);
            }
        }

        return characters.stream()
                .map(c -> {
                    HistoricalContext ctx = resolvePrimaryContext(c, visible);
                    List<Document> docs = ctx == null ? List.of() : docsByContextId.getOrDefault(ctx.getContextId(), List.of());
                    return mapToResponse(c, ctx, docs, visible);
                })
                .collect(Collectors.toList());
    }

    private CharacterResponse mapToResponse(Character character) {
        Predicate<HistoricalContext> visible = visibleContexts();
        HistoricalContext ctx = resolvePrimaryContext(character, visible);
        List<Document> contextDocs = ctx == null ? List.of() : documentRepository
            .findByEntityIdAndEntityTypeOrderByUploadDateDesc(ctx.getContextId(), EntityType.CONTEXT, false);
        return mapToResponse(character, ctx, contextDocs, visible);
    }

    /**
     * Linked contexts the caller may see. A school-wide character can be linked to a class-only, draft or hidden
     * context: its name must not show in the character's card or chat panel for everyone else.
     */
    private Predicate<HistoricalContext> visibleContexts() {
        return contentAccessPolicy.contextFilter(SecurityUtils.getRoleName());
    }

    private CharacterResponse mapToResponse(Character character, HistoricalContext ctx, List<Document> contextDocs,
                                            Predicate<HistoricalContext> visible) {
        List<CharacterResponse.EventInfo> events = contextDocs.stream()
            .map(doc -> CharacterResponse.EventInfo.builder()
                .id(doc.getDocId().toString())
                .name(doc.getTitle())
                .era(ctx.getEra())
                .year(ctx.getYear())
                .build())
            .collect(Collectors.toList());

        List<CharacterResponse.ContextInfo> contexts = character.getHistoricalContexts() == null ? List.of() : character.getHistoricalContexts().stream()
            .filter(visible)
            .map(hc -> CharacterResponse.ContextInfo.builder()
                .contextId(hc.getContextId().toString())
                .name(hc.getName())
                .build())
            .toList();

        return CharacterResponse.builder()
                .characterId(character.getCharacterId().toString())
                .name(character.getName())
                .title(character.getTitle())
                .background(character.getBackground())
                .imageUrl(character.getImageUrl())
                .modelUrl(character.getModelUrl())
                .personality(character.getPersonality())
                .voiceId(character.getVoiceId())
                .selfPronoun(character.getSelfPronoun())
                .addressPronoun(character.getAddressPronoun())
                .bornYear(character.getBornYear())
                .bornMonth(character.getBornMonth())
                .bornDay(character.getBornDay())
                .isBornBc(character.getIsBornBc())
                .deathYear(character.getDeathYear())
                .deathMonth(character.getDeathMonth())
                .deathDay(character.getDeathDay())
                .isDeathBc(character.getIsDeathBc())
                .isPublished(character.getIsPublished())
                .status(buildStatus(character.getIsPublished(), character.getDeletedAt()))
            .era(ctx != null ? ctx.getEra() : null)
                .events(events)
            .context(ctx == null ? null : CharacterResponse.ContextInfo.builder()
                .contextId(ctx.getContextId().toString())
                .name(ctx.getName())
                .build())
            .contexts(contexts)
                .createdBy(character.getCreatedBy() != null ? CharacterResponse.StaffInfo.builder()
                        .uid(character.getCreatedBy().getUid().toString())
                        .userName(character.getCreatedBy().getUserName())
                        .build() : null)
                .createdDate(character.getCreatedDate())
                .updatedDate(character.getUpdatedDate())
                .build();
    }

    private CharacterResponse mapToResponseWithInactive(Character character) {
        CharacterResponse response = mapToResponse(character);
        response.setStatus(buildStatus(character.getIsPublished(), character.getDeletedAt()));
        return response;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase();
    }

    private Set<HistoricalContext> resolveContexts(CreateCharacterRequest request) {
        if (request.getContextId() != null && !request.getContextId().isBlank()
                && request.getContextIds() != null && !request.getContextIds().isEmpty()) {
            throw new InvalidRequestException("Vui lòng cung cấp contextId hoặc contextIds, không phải cả hai");
        }

        Set<String> ids = new HashSet<>();
        if (request.getContextId() != null && !request.getContextId().isBlank()) {
            ids.add(request.getContextId());
        }
        if (request.getContextIds() != null) {
            request.getContextIds().stream()
                    .filter(id -> id != null && !id.isBlank())
                    .forEach(ids::add);
        }

        if (ids.isEmpty()) {
            return new HashSet<>();
        }

        log.warn("Create character request still uses deprecated context mapping fields: contextId/contextIds");

        List<UUID> uuids = ids.stream().map(UUID::fromString).toList();
        List<HistoricalContext> found = contextRepository.findAllById(uuids);
        if (found.size() != ids.size()) {
            Set<UUID> foundIds = found.stream().map(HistoricalContext::getContextId).collect(Collectors.toSet());
            for (String id : ids) {
                if (!foundIds.contains(UUID.fromString(id))) {
                    throw new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + id);
                }
            }
        }
        return new HashSet<>(found);
    }

    private HistoricalContext resolvePrimaryContext(Character character, Predicate<HistoricalContext> visible) {
        if (character.getHistoricalContexts() == null) return null;
        return character.getHistoricalContexts()
                .stream()
                .filter(visible)
                .sorted(Comparator.comparing(HistoricalContext::getContextId))
                .findFirst()
                .orElse(null);
    }

    private boolean isStaffOrAdmin(String role) {
        return ContentAccessPolicy.isStaff(role);
    }

    private ContentStatus buildStatus(Boolean isPublished, java.time.LocalDateTime deletedAt) {
        if (deletedAt != null) {
            return ContentStatus.INACTIVE;
        }
        if (!Boolean.TRUE.equals(isPublished)) {
            return ContentStatus.DRAFT;
        }
        return ContentStatus.ACTIVE;
    }
}
