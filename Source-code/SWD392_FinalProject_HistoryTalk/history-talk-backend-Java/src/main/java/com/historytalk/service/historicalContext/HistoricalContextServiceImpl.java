package com.historytalk.service.historicalContext;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.historytalk.dto.historicalContext.CreateHistoricalContextRequest;
import com.historytalk.dto.historicalContext.HistoricalContextResponse;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.historicalContext.UpdateHistoricalContextRequest;
import com.historytalk.entity.enums.ContentStatus;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.EventCategory;
import com.historytalk.entity.enums.EventEra;
import com.historytalk.entity.enums.FeatureCode;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.user.User;
import com.historytalk.exception.ForbiddenException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.security.ContentAccessPolicy;
import com.historytalk.service.payment.FeatureAccessService;
import com.historytalk.utils.ContentNames;
import com.historytalk.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class HistoricalContextServiceImpl implements HistoricalContextService {

        private final HistoricalContextRepository contextRepository;
        private final UserRepository userRepository;
        private final DocumentRepository documentRepository;
        private final ContextCascadeSoftDeleter contextCascadeSoftDeleter;
        private final ObjectMapper objectMapper;
        private final com.historytalk.service.document.SupabaseDocumentStorageService supabaseDocumentStorageService;
        private final ContentAccessPolicy contentAccessPolicy;
        private final com.historytalk.service.chat.AiServiceClient aiServiceClient;
        private final ContextCascadeRestorer contextCascadeRestorer;
        private final FeatureAccessService featureAccessService;

        @org.springframework.beans.factory.annotation.Autowired(required = false)
        private com.historytalk.repository.assignment.AssignmentRepository assignmentRepository;
    
    /**
     * Get all historical contexts with pagination and search
     */
    @Transactional(readOnly = true)
        public PaginatedResponse<HistoricalContextResponse> getAllContexts(
            String search, EventEra era, EventCategory category, Pageable pageable, String role) {
        
        log.info("Fetching historical contexts with search: {}, era: {}, category: {}", search, era, category);
        
        boolean includeDraft = isStaffOrAdmin(role);
        boolean includeDeleted = false;
        Page<HistoricalContext> page = contextRepository
            .findAllWithSearch(normalize(search), era, category, includeDraft, includeDeleted, pageable);
        
        return mapPageToPaginatedResponse(page);
    }

    /**
     * Get all historical contexts as simple list (no pagination)
     */
    @Transactional(readOnly = true)
    public List<HistoricalContextResponse> getAllContextsSimple(String search, String role) {
        log.info("Fetching all historical contexts with search: {}", search);
        boolean includeDraft = isStaffOrAdmin(role);
        boolean includeDeleted = false;
        return withFeatureGates(contextRepository
                .findAllSimple(normalize(search), includeDraft, includeDeleted)
                .stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList()));
    }
    
    /**
     * Get a specific historical context by ID
     */
    @Transactional(readOnly = true)
    public HistoricalContextResponse getContextById(String contextId, String role) {
        log.info("Fetching historical context with ID: {}", contextId);
        
        HistoricalContext context = contextRepository.findById(UUID.fromString(contextId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId));

        // Drafts, deleted rows and other schools' local content are hidden (reported as not found)
        if (!contentAccessPolicy.canView(context, role)) {
            throw new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId);
        }
        
        return withFeatureGates(mapToResponse(context));
    }
    
    /**
     * Create a new historical context (Staff only)
     */
    @Transactional
    public HistoricalContextResponse createContext(
            CreateHistoricalContextRequest request, String userId) {
        
        log.info("Creating historical context: {} by user: {}", request.getName(), userId);
        
        // Check for duplicate name among active global contexts only
        String name = ContentNames.clean(request.getName());
        contextRepository.lockGlobalNames();
        if (contextRepository.existsByNameIgnoreCaseAndSchoolIsNullAndDeletedAtIsNull(name)) {
            throw new InvalidRequestException("Bối cảnh lịch sử đã tồn tại");
        }

        User user = userRepository.findById(UUID.fromString(userId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng: " + userId));

        // Global contexts are created by content staff only; teachers use /teacher/local-contents
        if (!isStaffOrAdmin(user.getRole() != null ? user.getRole().name() : null)) {
            throw new InvalidRequestException("Bạn không có quyền tạo bối cảnh lịch sử");
        }

        HistoricalContext context = HistoricalContext.builder()
                .name(name)
                .description(request.getDescription())
                .era(request.getEra())
                .category(request.getCategory())
                .year(request.getYear())
                .startYear(request.getStartYear())
                .endYear(request.getEndYear())
                .isBC(request.getIsBC() != null ? request.getIsBC() : false)
                .location(request.getLocation())
                .imageUrl(request.getImageUrl())
                .videoUrl(request.getVideoUrl())
                .isPublished(!Boolean.TRUE.equals(request.getIsDraft() != null ? request.getIsDraft() : true))
                .battleMap(serializeBattleMap(request.getBattleMap()))
                .storyScript(serializeStoryScript(request.getStoryScript()))
                .createdBy(user)
                .build();

        HistoricalContext savedContext = contextRepository.save(context);
        log.info("Historical context created successfully with ID: {}", savedContext.getContextId());
        
        return mapToResponse(savedContext);
    }
    
    /**
     * Update a historical context (Only creator or admin can update)
     */
    @Transactional
    public HistoricalContextResponse updateContext(
            String contextId, UpdateHistoricalContextRequest request, 
            String userId, String userRole) {
        
        log.info("Updating historical context with ID: {}", contextId);
        
        HistoricalContext context = contextRepository.findById(UUID.fromString(contextId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId));
        
        // Check if user has permission to update (staff/admin) and target is global content
        if (!isStaffOrAdmin(userRole)) {
            throw new InvalidRequestException("Bạn không có quyền cập nhật bối cảnh lịch sử này");
        }
        if (context.getSchool() != null) {
            throw new ForbiddenException("Không thể chỉnh sửa bối cảnh nội bộ của trường qua endpoint hệ thống");
        }
        
        // Check for duplicate name among active global contexts only (if name is being changed)
        String name = ContentNames.clean(request.getName());
        if (name != null && !ContentNames.same(name, context.getName())) {
            contextRepository.lockGlobalNames();
            if (contextRepository.existsByNameIgnoreCaseAndSchoolIsNullAndDeletedAtIsNullAndContextIdNot(name, UUID.fromString(contextId))) {
                throw new InvalidRequestException("Bối cảnh lịch sử \"" + name + "\" đã tồn tại");
            }
        }
        
        // Update fields
        if (name != null) {
            context.setName(name);
        }
        if (request.getDescription() != null) {
            context.setDescription(request.getDescription());
        }
        if (request.getEra() != null) {
            context.setEra(request.getEra());
        }
        if (request.getCategory() != null) {
            context.setCategory(request.getCategory());
        }
        if (request.getYear() != null) {
            context.setYear(request.getYear());
        }
        if (request.getStartYear() != null) {
            context.setStartYear(request.getStartYear());
        }
        if (request.getEndYear() != null) {
            context.setEndYear(request.getEndYear());
        }
        if (request.getIsBC() != null) {
            context.setIsBC(request.getIsBC());
        }
        if (request.getLocation() != null) {
            context.setLocation(request.getLocation());
        }
        if (request.getImageUrl() != null) {
            context.setImageUrl(request.getImageUrl());
        }
        if (request.getVideoUrl() != null) {
            context.setVideoUrl(request.getVideoUrl());
        }
        if (request.getIsPublished() != null) {
            context.setIsPublished(request.getIsPublished());
        }
        // battleMap: null (or an absent key) keeps the stored map; deleteBattleMap removes it.
        if (request.getBattleMap() != null) {
            context.setBattleMap(serializeBattleMap(request.getBattleMap()));
        }
        // storyScript: absent key keeps the stored script, an explicit null deletes it ("Xóa kịch bản")
        if (request.isStoryScriptPresent()) {
            context.setStoryScript(serializeStoryScript(request.getStoryScript()));
        }
        HistoricalContext updatedContext = contextRepository.save(context);
        log.info("Historical context updated successfully with ID: {}", contextId);
        
        return mapToResponse(updatedContext);
    }
    
    @Override
    @Transactional
    public HistoricalContextResponse deleteBattleMap(String contextId, String userRole) {
        HistoricalContext context = contextRepository.findById(UUID.fromString(contextId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId));
        if (!isStaffOrAdmin(userRole)) {
            throw new InvalidRequestException("Bạn không có quyền cập nhật bối cảnh lịch sử này");
        }
        if (context.getSchool() != null) {
            throw new ForbiddenException("Không thể chỉnh sửa bối cảnh nội bộ của trường qua endpoint hệ thống");
        }
        // Closed (ARCHIVED) assignments count too: students still compare their drawing with this map
        if (assignmentRepository != null && assignmentRepository.existsByAssignmentTypeAndTargetIdAndStatusNotAndDeletedAtIsNull(
                com.historytalk.entity.enums.AssignmentType.BATTLE_MAP_MEMORY, context.getContextId(),
                com.historytalk.entity.enums.AssignmentStatus.CANCELLED)) {
            throw new InvalidRequestException(
                    "Không thể xóa lược đồ vì đang có bài tập thử thách trí nhớ bản đồ dùng nó (kể cả bài đã đóng). Bạn vẫn có thể soạn lược đồ mới thay thế.");
        }
        context.setBattleMap(null);
        HistoricalContext saved = contextRepository.save(context);
        log.info("Battle map of historical context {} deleted", contextId);
        return mapToResponse(saved);
    }

        /**
         * Delete a historical context (only creator or admin)
         */
    @Transactional
    public void deleteContext(String contextId, String userId, String userRole) {
        log.info("Deleting historical context with ID: {}", contextId);
        
        HistoricalContext context = contextRepository.findById(UUID.fromString(contextId))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy bối cảnh lịch sử với ID: " + contextId
                ));
        
        // Check if user has permission to delete (staff/admin) and target is global content
        if (!isStaffOrAdmin(userRole)) {
            throw new InvalidRequestException("Bạn không có quyền xóa bối cảnh lịch sử này");
        }
        if (context.getSchool() != null) {
            throw new ForbiddenException("Không thể xóa bối cảnh nội bộ của trường qua endpoint hệ thống");
        }
        
        cleanupContextAssetsAndDocuments(context);
        contextRepository.delete(context);
        log.info("Historical context deleted successfully with ID: {}", contextId);
    }
    
    /**
     * Soft delete a historical context and trigger manual cascade to its children
     */
    @Transactional
    public void softDeleteContext(String contextId, String userId, String userRole) {
        log.info("Soft deleting historical context with ID: {}", contextId);
        
        HistoricalContext context = contextRepository.findById(UUID.fromString(contextId))
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy bối cảnh lịch sử với ID: " + contextId
                ));
        
        if (!isStaffOrAdmin(userRole)) {
            throw new InvalidRequestException("Bạn không có quyền xóa mềm bối cảnh lịch sử này");
        }
        if (context.getSchool() != null) {
            throw new ForbiddenException("Không thể xóa mềm bối cảnh nội bộ của trường qua endpoint hệ thống");
        }
        
        java.time.LocalDateTime now = java.time.LocalDateTime.now(java.time.ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        context.setDeletedAt(now);
        contextRepository.save(context);

        // Cascade to Documents
        documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(
                context.getContextId(), EntityType.CONTEXT, true)
            .forEach(doc -> doc.setDeletedAt(now));

        // Chat sessions/messages, quizzes and map pins share the context's timestamp
        contextCascadeSoftDeleter.softDeleteChildren(context, now);

        log.info("Historical context soft-deleted successfully with ID: {}", contextId);
    }

    @Transactional(readOnly = true)
    public List<HistoricalContextResponse> getDeletedContexts() {
        return contextRepository.findAllDeleted().stream()
                .map(this::mapToResponseWithInactive)
                .toList();
    }

    @Transactional
    public void restoreContext(String contextId) {
        UUID uuid = UUID.fromString(contextId);
        HistoricalContext context = contextRepository.findById(uuid)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy bối cảnh lịch sử với ID: " + contextId));
        if (context.getSchool() == null && context.getDeletedAt() != null) {
            contextRepository.lockGlobalNames();
            if (contextRepository.existsByNameIgnoreCaseAndSchoolIsNullAndDeletedAtIsNullAndContextIdNot(
                    ContentNames.clean(context.getName()), uuid)) {
                throw new InvalidRequestException("Bối cảnh lịch sử \"" + context.getName() + "\" đã tồn tại");
            }
        }
        // Read before restoreById clears it: the cascade restore matches children on this exact value
        java.time.LocalDateTime deletedAt = context.getDeletedAt();
        int updated = contextRepository.restoreById(uuid);
        if (updated == 0) {
            throw new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId);
        }
        documentRepository.findByEntityIdAndEntityType(uuid, EntityType.CONTEXT)
                .forEach(doc -> doc.setDeletedAt(null));
        contextCascadeRestorer.restoreChildren(uuid, deletedAt);
    }

    @Transactional
    public void permanentDeleteContext(String contextId) {
        UUID uuid = UUID.fromString(contextId);
        contextRepository.findById(uuid).ifPresent(this::cleanupContextAssetsAndDocuments);
        contextRepository.deleteById(uuid);
    }

    private void cleanupContextAssetsAndDocuments(HistoricalContext context) {
        documentRepository.findByEntityIdAndEntityType(context.getContextId(), EntityType.CONTEXT)
                .forEach(doc -> {
                    supabaseDocumentStorageService.deleteDocumentStorageAssets(doc.getFileUrl(), doc.getContent());
                    aiServiceClient.deleteDocumentAsync(doc.getDocId().toString());
                    documentRepository.delete(doc);
                });
        supabaseDocumentStorageService.safeDeleteStorageObject(context.getImageUrl());
    }

    /**
     * Helper method to map entity to response DTO
     */
    private HistoricalContextResponse mapToResponse(HistoricalContext context) {
        return HistoricalContextResponse.builder()
                .contextId(context.getContextId().toString())
                .name(context.getName())
                .description(context.getDescription())
                .era(context.getEra())
                .category(context.getCategory())
                .year(context.getYear())
                .startYear(context.getStartYear())
                .endYear(context.getEndYear())
                .period(context.getStartYear() != null && context.getEndYear() != null
                        ? context.getStartYear() + "\u2013" + context.getEndYear()
                        : null)
                .yearLabel(context.getYear() != null
                        ? context.getYear() + (Boolean.TRUE.equals(context.getIsBC()) ? " TCN" : " SCN")
                        : null)
                .isBC(context.getIsBC())
                .location(context.getLocation())
                .imageUrl(context.getImageUrl())
                .videoUrl(context.getVideoUrl())
                .battleMap(deserializeJson(context.getBattleMap()))
                .storyScript(visibleStoryScript(context.getStoryScript()))
            .isPublished(context.getIsPublished())
            .status(buildStatus(context.getIsPublished(), context.getDeletedAt()))
                .createdBy(context.getCreatedBy() != null ? HistoricalContextResponse.CreatedByInfo.builder()
                        .uid(context.getCreatedBy().getUid().toString())
                        .userName(context.getCreatedBy().getUserName())
                        .build() : null)
                .createdDate(context.getCreatedDate())
                .updatedDate(context.getUpdatedDate())
                .build();
    }

    private HistoricalContextResponse mapToResponseWithInactive(HistoricalContext context) {
        HistoricalContextResponse response = mapToResponse(context);
        response.setStatus(buildStatus(context.getIsPublished(), context.getDeletedAt()));
        return response;
    }
    
    /**
     * Helper method to map page to paginated response
     */
    private PaginatedResponse<HistoricalContextResponse> mapPageToPaginatedResponse(
            Page<HistoricalContext> page) {
        
        return PaginatedResponse.<HistoricalContextResponse>builder()
                .content(withFeatureGates(page.getContent().stream()
                        .map(this::mapToResponse)
                        .toList()))
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .currentPage(page.getNumber() + 1)
                .pageSize(page.getSize())
                .hasNext(page.hasNext())
                .hasPrevious(page.hasPrevious())
                .build();
    }

    /**
     * A signed-in caller whose tier lacks VIDEO, VISUAL_NOVEL or MAP gets videoUrl, storyScript or battleMap
     * emptied on the response copy. Anonymous callers keep video and story but never get the battle map.
     */
    private HistoricalContextResponse withFeatureGates(HistoricalContextResponse response) {
        withFeatureGates(List.of(response));
        return response;
    }

    private List<HistoricalContextResponse> withFeatureGates(List<HistoricalContextResponse> responses) {
        if (responses.isEmpty()) {
            return responses;
        }
        String userId = SecurityUtils.getUserId();
        if (userId == null) {
            // The map is not public: guests never get the battle map. Video and story stay public.
            responses.forEach(r -> r.setBattleMap(null));
            return responses;
        }
        UUID uid = UUID.fromString(userId);
        Set<FeatureCode> features = featureAccessService.featuresOf(uid);
        boolean hideVideo = !features.contains(FeatureCode.VIDEO);
        boolean hideStory = !features.contains(FeatureCode.VISUAL_NOVEL);
        boolean hideMap = !features.contains(FeatureCode.MAP);
        for (HistoricalContextResponse r : responses) {
            if (hideVideo) r.setVideoUrl(null);
            if (hideStory) r.setStoryScript(null);
            if (hideMap) r.setBattleMap(null);
        }
        return responses;
    }

        private String normalize(String value) {
                return value == null ? "" : value.trim().toLowerCase();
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

    // ────────────────────────────────────────────────────────────────────────
    // battleMap JSON helpers
    // ────────────────────────────────────────────────────────────────────────

    private static final Set<String> VALID_BATTLE_MAP_MODES = Set.of("custom", "image");

    private static final Set<String> VALID_SYMBOL_TYPES = Set.of(
            "arrow", "flank", "march", "retreat",
            "infantry", "cavalry", "archer", "artillery", "armor",
            "navy", "airforce", "headquarters", "fort", "camp",
            "defenseLine", "stakes", "ambush", "clash", "victory",
            "destroyed", "step", "label"
    );

    /**
     * Validates and serialises a battleMap Object (from the request DTO) into
     * the JSON string stored in the DB column.
     *
     * @param raw The object supplied by the admin (may be a Map, String, or null).
     * @return JSON string ready for DB storage, or null if raw is null.
     * @throws InvalidRequestException if the object violates the isBattleMap contract.
     */
    private String serializeBattleMap(Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            String json = raw instanceof String s ? s : objectMapper.writeValueAsString(raw);
            @SuppressWarnings("unchecked")
            Map<String, Object> map =
                    objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});

            // version must be 1
            Object version = map.get("version");
            if (!Integer.valueOf(1).equals(version) && !"1".equals(String.valueOf(version))) {
                throw new InvalidRequestException("battleMap.version phải là 1");
            }

            // mode must be 'custom' or 'image'
            Object mode = map.get("mode");
            if (mode == null || !VALID_BATTLE_MAP_MODES.contains(mode.toString())) {
                throw new InvalidRequestException("battleMap.mode phải là 'custom' hoặc 'image'. Nhận: " + mode);
            }

            // imageUrl must be a non-blank string
            Object imageUrl = map.get("imageUrl");
            if (imageUrl == null || imageUrl.toString().isBlank()) {
                throw new InvalidRequestException("battleMap.imageUrl không được để trống");
            }

            // imageSource max 500 chars
            Object imageSource = map.get("imageSource");
            if (imageSource != null && imageSource.toString().length() > 500) {
                throw new InvalidRequestException("battleMap.imageSource tối đa 500 ký tự");
            }

            // Validate symbols if present
            Object symbolsRaw = map.get("symbols");
            if (symbolsRaw instanceof java.util.List<?> symbols) {
                for (Object sym : symbols) {
                    if (sym instanceof Map<?, ?> symMap) {
                        Object symType = symMap.get("type");
                        if (symType != null && !VALID_SYMBOL_TYPES.contains(symType.toString())) {
                            throw new InvalidRequestException("battleMap.symbols[].type không hợp lệ: " + symType);
                        }
                    }
                }
            }

            return json;
        } catch (JsonProcessingException ex) {
            throw new InvalidRequestException("battleMap không phải JSON hợp lệ: " + ex.getMessage());
        }
    }


    // ────────────────────────────────────────────────────────────────────────
    // storyScript JSON helpers
    // ────────────────────────────────────────────────────────────────────────

    static final int STORY_MAX_NODES = StoryScripts.MAX_NODES;
    static final int STORY_MAX_BYTES = StoryScripts.MAX_BYTES;

    /** Validates a story script from the request; see {@link StoryScripts#serialize}. */
    private String serializeStoryScript(Object raw) {
        return StoryScripts.serialize(raw, objectMapper);
    }

    /**
     * Story script as returned to the caller: staff get drafts too; learners and public callers
     * only get a published script, otherwise null (the key itself is always present).
     */
    private Object visibleStoryScript(String json) {
        return StoryScripts.visible(deserializeJson(json), isStaffOrAdmin(SecurityUtils.getRoleName()));
    }

    /**
     * Deserialises a stored JSON string back to an Object so Jackson serialises it
     * as a real JSON object (not a JSON-escaped string) in the HTTP response.
     */
    private Object deserializeJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Object>() {});
        } catch (JsonProcessingException ex) {
            log.warn("Could not deserialize battleMap — returning raw string: {}", ex.getMessage());
            return json;
        }
    }
}
