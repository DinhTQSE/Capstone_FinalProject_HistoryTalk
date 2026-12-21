package com.historytalk.service.localcontent;

import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.historicalContext.CreateHistoricalContextDocumentRequest;
import com.historytalk.dto.historicalContext.HistoricalContextDocumentResponse;
import com.historytalk.dto.historicalContext.UpdateHistoricalContextDocumentRequest;
import com.historytalk.dto.quiz.CreateQuizRequest;
import com.historytalk.dto.quiz.QuestionRequest;
import com.historytalk.dto.quiz.QuestionResponse;
import com.historytalk.dto.quiz.QuizStaffResponse;
import com.historytalk.dto.quiz.UpdateQuizRequest;
import com.historytalk.dto.localcontent.*;
import com.historytalk.entity.character.Character;
import com.historytalk.entity.document.Document;
import com.historytalk.entity.enums.ContentScope;
import com.historytalk.entity.enums.ContentStatus;
import com.historytalk.entity.enums.DocumentType;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.ForbiddenException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.exception.UnauthorizedException;
import com.historytalk.repository.DocumentRepository;
import com.historytalk.repository.ClassLocalContentRepository;
import com.historytalk.entity.localcontent.ClassLocalContent;
import com.historytalk.repository.LocalCharacterRepository;
import com.historytalk.repository.LocalContextRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.security.UserPrincipal;
import com.historytalk.service.chat.AiServiceClient;
import com.historytalk.service.historicalContext.StoryScripts;
import com.historytalk.utils.ContentNames;
import com.historytalk.utils.SecurityUtils;
import com.historytalk.service.character.CharacterPronouns;
import com.historytalk.service.speech.CharacterVoices;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Implementation of {@link LocalContentService}.
 *
 * <p><b>Business rules enforced here:</b>
 * <ul>
 *   <li>Teacher can only create/edit/delete content belonging to their own school.</li>
 *   <li>Teacher can only edit content they personally created.</li>
 *   <li>A teacher cannot have two CLASS_ONLY contexts of the same name in one class, nor two SCHOOL_WIDE ones.
 *       One of each may share a name, and so may different teachers' contexts.</li>
 *   <li>SCHOOL_WIDE content is visible to all teachers of the same school (read only for others).</li>
 *   <li>School Admin can change status (DRAFT ↔ PUBLISHED ↔ INACTIVE) for any content in their school.</li>
 *   <li>Students see only PUBLISHED content (enforced at assignment layer).</li>
 *   <li>Platform (HistoryTalk) bears zero responsibility for local content accuracy.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class LocalContentServiceImpl implements LocalContentService {

    /** MSG11 – insufficient permissions (HTTP 403). */
    private static final String MSG11 = "Bạn không có quyền thực hiện thao tác này.";

    private final LocalContextRepository localContextRepo;
    private final LocalCharacterRepository localCharacterRepo;
    private final UserRepository userRepository;
    private final SchoolRepository schoolRepository;
    private final DocumentRepository documentRepository;
    private final AiServiceClient aiServiceClient;
    private final ClassLocalContentRepository classLocalContentRepo;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    /** Roles that see a local story while it is still a draft; students only get a published one. */
    private static final java.util.Set<String> STORY_DRAFT_READERS =
            java.util.Set.of("TEACHER", "SCHOOL_ADMIN", "CONTENT_ADMIN", "SYSTEM_ADMIN");
    private final com.historytalk.service.historicalContext.strategy.DocumentProcessorFactory documentProcessorFactory;
    private final com.historytalk.repository.QuizRepository quizRepository;
    private final com.historytalk.repository.QuestionRepository questionRepository;
    private final com.historytalk.service.quiz.QuizService quizService;
    private final com.historytalk.repository.classroom.ClassStudentRepository classStudentRepository;
    private final com.historytalk.repository.classroom.ClassroomRepository classroomRepository;
    private final com.historytalk.repository.DocumentMediaMetadataRepository mediaMetadataRepository;
    private final com.historytalk.service.historicalContext.ContextCascadeSoftDeleter contextCascadeSoftDeleter;
    private final com.historytalk.service.historicalContext.ContextCascadeRestorer contextCascadeRestorer;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.repository.assignment.AssignmentRepository assignmentRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.service.document.PdfExtractionService pdfExtractionService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.service.document.SupabaseDocumentStorageService supabaseDocumentStorageService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.repository.ChatSessionRepository chatSessionRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.historytalk.service.common.CascadeSoftDeleteHelper cascadeSoftDeleteHelper;

    // ══════════════════════════════════════════════════════════════════════════
    // TEACHER — Context
    // ══════════════════════════════════════════════════════════════════════════

    @Override
    @Transactional
    public LocalContentResponse createLocalContext(CreateLocalContextRequest req, UserPrincipal principal) {
        School school = resolveSchool(principal);
        if (!Boolean.TRUE.equals(school.getLocalHistoryPolicyAccepted())) {
            throw new InvalidRequestException("Trường chưa xác nhận cam kết nội dung do giáo viên soạn. Vui lòng nhờ Quản trị viên trường đăng nhập và xác nhận trước.");
        }
        User teacher = resolveUser(principal);

        boolean publish = req.getIsPublished() != null ? req.getIsPublished() : true;

        ContentScope scope = req.getContentScope() != null ? req.getContentScope() : ContentScope.CLASS_ONLY;
        String name = ContentNames.clean(req.getName());
        ensureContextNameFree(null, name, scope, parseClassIds(req.getClassIds()), false, teacher, school.getId());

        HistoricalContext ctx = HistoricalContext.builder()
                .name(name)
                .description(req.getDescription())
                .era(req.getEra())
                .category(req.getCategory())
                .year(req.getYear())
                .startYear(req.getStartYear())
                .endYear(req.getEndYear())
                .isBC(req.getIsBC() != null ? req.getIsBC() : false)
                .location(req.getLocation())
                .imageUrl(req.getImageUrl())
                .videoUrl(req.getVideoUrl())
                .isPublished(publish)
                .contentStatus(publish ? ContentStatus.ACTIVE : ContentStatus.DRAFT)
                .approvedBy(publish ? teacher : null)
                .school(school)
                .contentScope(scope)
                .latitude(req.getLatitude())
                .longitude(req.getLongitude())
                .createdBy(teacher)
                .battleMap(serializeBattleMap(req.getBattleMap()))
                .build();

        ctx = localContextRepo.save(ctx);
        saveClassAssignments(ctx.getContextId(), EntityType.CONTEXT, req.getClassIds(), teacher.getUid(), school.getId());
        log.info("Teacher {} created local context {} (scope={}, published={}) for school {}",
                teacher.getUid(), ctx.getContextId(), ctx.getContentScope(), ctx.getIsPublished(), school.getId());
        return mapContextToResponse(ctx);
    }

    @Override
    @Transactional
    public LocalContentResponse updateLocalContext(String contextId, UpdateLocalContextRequest req, UserPrincipal principal) {
        School school = resolveSchool(principal);
        User teacher = resolveUser(principal);
        HistoricalContext ctx = findLocalContextOwned(contextId, school.getId(), teacher.getUid());

        ensureContextNameFreeAfterUpdate(ctx, req, teacher, school.getId());

        // Patch only non-null fields
        if (StringUtils.hasText(req.getName()))        ctx.setName(ContentNames.clean(req.getName()));
        if (StringUtils.hasText(req.getDescription())) ctx.setDescription(req.getDescription());
        if (req.getEra() != null)                      ctx.setEra(req.getEra());
        if (req.getCategory() != null)                 ctx.setCategory(req.getCategory());
        if (req.getYear() != null)                     ctx.setYear(req.getYear());
        if (req.getStartYear() != null)                ctx.setStartYear(req.getStartYear());
        if (req.getEndYear() != null)                  ctx.setEndYear(req.getEndYear());
        if (req.getIsBC() != null)                     ctx.setIsBC(req.getIsBC());
        if (StringUtils.hasText(req.getLocation()))    ctx.setLocation(req.getLocation());
        if (StringUtils.hasText(req.getImageUrl()))    ctx.setImageUrl(req.getImageUrl());
        if (StringUtils.hasText(req.getVideoUrl()))    ctx.setVideoUrl(req.getVideoUrl());
        if (req.getLatitude() != null)                 ctx.setLatitude(req.getLatitude());
        if (req.getLongitude() != null)                ctx.setLongitude(req.getLongitude());
        if (req.getBattleMap() != null) {
            String serializedBattleMap = serializeBattleMap(req.getBattleMap());
            if (!com.historytalk.service.assignment.BattleMapScorer.isGradableMap(serializedBattleMap, objectMapper)) {
                ensureNotReferencedByAssignment(
                        com.historytalk.entity.enums.AssignmentType.BATTLE_MAP_MEMORY,
                        ctx.getContextId(),
                        "Không thể đổi lược đồ sang dạng không chấm được vì đang có bài tập thử thách trí nhớ bản đồ giao cho học sinh. Vui lòng hủy bài tập trước.");
            }
            ctx.setBattleMap(serializedBattleMap);
        }
        // storyScript: absent key keeps the stored script, an explicit null deletes it
        if (req.isStoryScriptPresent()) {
            String serializedStory = StoryScripts.serialize(req.getStoryScript(), objectMapper);
            if (!com.historytalk.service.assignment.StoryScriptGrader.isPlayablePublished(serializedStory, objectMapper)) {
                ensureNotReferencedByAssignment(
                        com.historytalk.entity.enums.AssignmentType.VISUAL_NOVEL_READING,
                        ctx.getContextId(),
                        "Không thể xóa hoặc gỡ xuất bản kịch bản Visual Novel vì đang có bài tập giao cho học sinh sử dụng. Vui lòng hủy bài tập trước.");
            }
            ctx.setStoryScript(serializedStory);
        }

        if (req.getIsPublished() != null) {
            ctx.setIsPublished(req.getIsPublished());
            ctx.setContentStatus(req.getIsPublished() ? ContentStatus.ACTIVE : ContentStatus.DRAFT);
            ctx.setApprovedBy(req.getIsPublished() ? teacher : null);
        }
        if (req.getContentScope() != null)             ctx.setContentScope(req.getContentScope());

        if (req.getClassIds() != null) {
            saveClassAssignments(ctx.getContextId(), EntityType.CONTEXT, req.getClassIds(), teacher.getUid(), school.getId());
        }
        if (req.getIsPublished() != null || req.getContentScope() != null || req.getClassIds() != null) {
            ensureAssignedClassesKeepAccess(ctx);
        }

        // Checked last, against the context's final state (status, scope, classes) of this same request.
        if (req.isStoryScriptPresent() && StoryScripts.isPublished(ctx.getStoryScript(), objectMapper)) {
            ensureStoryPublishable(ctx);
        } else if (req.getContentScope() != null || req.getClassIds() != null) {
            draftStoryIfSpeakersHidden(ctx);
        }

        ctx = localContextRepo.save(ctx);
        log.info("Teacher {} updated local context {}", teacher.getUid(), ctx.getContextId());
        return mapContextToResponse(ctx);
    }

    @Override
    @Transactional
    public LocalContentResponse deleteLocalBattleMap(String contextId, UserPrincipal principal) {
        School school = resolveSchool(principal);
        User teacher = resolveUser(principal);
        HistoricalContext ctx = findLocalContextOwned(contextId, school.getId(), teacher.getUid());

        // Closed (ARCHIVED) assignments count too: students still compare their drawing with this map
        ensureNotReferencedByAssignment(
                com.historytalk.entity.enums.AssignmentType.BATTLE_MAP_MEMORY,
                ctx.getContextId(),
                "Không thể xóa lược đồ vì đang có bài tập thử thách trí nhớ bản đồ dùng nó (kể cả bài đã đóng). Bạn vẫn có thể soạn lược đồ mới thay thế.");
        ctx.setBattleMap(null);
        ctx = localContextRepo.save(ctx);
        log.info("Teacher {} deleted the battle map of local context {}", teacher.getUid(), ctx.getContextId());
        return mapContextToResponse(ctx);
    }

    /**
     * A published local story must only show what its students can see: the context itself must be published, and
     * every narrator / speaker must be a published local character linked to the context whose scope covers the
     * context's (otherwise the player shows that character's lines as the narrator, without name or portrait).
     */
    private void ensureStoryPublishable(HistoricalContext ctx) {
        if (!isVisibleToStudents(ctx.getIsPublished(), ctx.getContentStatus())) {
            throw new InvalidRequestException("Hãy xuất bản bối cảnh trước khi xuất bản kịch bản kể chuyện.");
        }
        Set<String> ids = StoryScripts.characterIds(ctx.getStoryScript(), objectMapper);
        if (ids.isEmpty()) {
            return;
        }
        Set<UUID> contextClasses = new HashSet<>(classLocalContentRepo
                .findClassIdsByEntityIdAndEntityType(ctx.getContextId(), EntityType.CONTEXT));

        List<String> problems = new ArrayList<>();
        for (String id : ids) {
            Character c = parseUuid(id).flatMap(localCharacterRepo::findById).orElse(null);
            String problem = characterProblem(c, ctx, contextClasses);
            if (problem != null) {
                problems.add(problem);
            }
        }
        if (!problems.isEmpty()) {
            throw new InvalidRequestException("Chưa xuất bản được kịch bản: học sinh sẽ không thấy nhân vật "
                    + String.join(", ", problems) + ". Hãy xuất bản/liên kết nhân vật hoặc chuyển kịch bản về bản nháp.");
        }
    }

    /** Why students of the context would not see this story character, or null when they would. */
    private String characterProblem(Character c, HistoricalContext ctx, Set<UUID> contextClasses) {
        if (c == null) {
            return "một nhân vật đã bị xóa";
        }
        if (c.getDeletedAt() != null) {
            return c.getName() + " (đã bị xóa)";
        }
        boolean linked = c.getHistoricalContexts() != null && c.getHistoricalContexts().stream()
                .anyMatch(hc -> ctx.getContextId().equals(hc.getContextId()));
        if (!linked) {
            return c.getName() + " (chưa liên kết với bối cảnh)";
        }
        if (!isVisibleToStudents(c.getIsPublished(), c.getContentStatus())) {
            return c.getName() + " (chưa xuất bản)";
        }
        if (!scopeCovers(c, ctx, contextClasses)) {
            return c.getName() + " (phạm vi lớp hẹp hơn bối cảnh)";
        }
        return null;
    }

    /** Published, not deleted local stories among these contexts that show the character. */
    private List<HistoricalContext> publishedStoriesShowing(Character c, java.util.Collection<HistoricalContext> contexts) {
        String id = c.getCharacterId().toString();
        return contexts.stream()
                .filter(ctx -> ctx.getSchool() != null && ctx.getDeletedAt() == null)
                .filter(ctx -> StoryScripts.isPublished(ctx.getStoryScript(), objectMapper))
                .filter(ctx -> StoryScripts.characterIds(ctx.getStoryScript(), objectMapper).contains(id))
                .distinct()
                .toList();
    }

    /**
     * Cascade after a character change (delete, hide/unpublish, unlink, narrower scope or classes): a published story
     * that shows the character but whose students no longer see it goes back to draft, its content kept.
     */
    private void draftStoriesHiding(Character c, java.util.Collection<HistoricalContext> contexts) {
        for (HistoricalContext ctx : publishedStoriesShowing(c, contexts)) {
            Set<UUID> contextClasses = new HashSet<>(classLocalContentRepo
                    .findClassIdsByEntityIdAndEntityType(ctx.getContextId(), EntityType.CONTEXT));
            if (characterProblem(c, ctx, contextClasses) != null) {
                ensureStoryNotAssigned(ctx);
                ctx.setStoryScript(StoryScripts.asDraft(ctx.getStoryScript(), objectMapper));
                localContextRepo.save(ctx);
                log.info("Local story of context {} moved to draft: character {} is no longer visible to its students",
                        ctx.getContextId(), c.getCharacterId());
            }
        }
    }

    /** Cascade after a context's scope/classes change: its published story goes back to draft if a speaker no longer fits. */
    private void draftStoryIfSpeakersHidden(HistoricalContext ctx) {
        if (!StoryScripts.isPublished(ctx.getStoryScript(), objectMapper)) {
            return;
        }
        Set<UUID> contextClasses = new HashSet<>(classLocalContentRepo
                .findClassIdsByEntityIdAndEntityType(ctx.getContextId(), EntityType.CONTEXT));
        boolean hidden = StoryScripts.characterIds(ctx.getStoryScript(), objectMapper).stream()
                .map(id -> parseUuid(id).flatMap(localCharacterRepo::findById).orElse(null))
                .anyMatch(c -> characterProblem(c, ctx, contextClasses) != null);
        if (hidden) {
            ensureStoryNotAssigned(ctx);
            ctx.setStoryScript(StoryScripts.asDraft(ctx.getStoryScript(), objectMapper));
            log.info("Local story of context {} moved to draft: a speaker no longer covers the context's classes", ctx.getContextId());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<LocalStoryUsageResponse> getCharacterPublishedStories(String characterId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        Character c = requireLocalCharacter(UUID.fromString(characterId), schoolId);
        return publishedStoriesShowing(c, c.getHistoricalContexts()).stream()
                .map(ctx -> new LocalStoryUsageResponse(ctx.getContextId().toString(), ctx.getName(),
                        StoryScripts.title(ctx.getStoryScript(), objectMapper)))
                .toList();
    }

    private static boolean isVisibleToStudents(Boolean isPublished, ContentStatus status) {
        return Boolean.TRUE.equals(isPublished) && (status == null || status == ContentStatus.ACTIVE);
    }

    /** A SCHOOL_WIDE character reaches everyone; a CLASS_ONLY one only covers a CLASS_ONLY context within its classes. */
    private boolean scopeCovers(Character c, HistoricalContext ctx, Set<UUID> contextClasses) {
        if (c.getSchool() == null || c.getContentScope() != ContentScope.CLASS_ONLY) {
            return true;
        }
        if (ctx.getContentScope() != ContentScope.CLASS_ONLY) {
            return false;
        }
        return new HashSet<>(classLocalContentRepo.findClassIdsByEntityIdAndEntityType(c.getCharacterId(), EntityType.CHARACTER))
                .containsAll(contextClasses);
    }

    private static Optional<UUID> parseUuid(String value) {
        try {
            return Optional.of(UUID.fromString(value));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    @Override
    @Transactional
    public void deleteLocalContext(String contextId, UserPrincipal principal) {
        School school = resolveSchool(principal);
        User teacher = resolveUser(principal);
        HistoricalContext ctx = findLocalContextOwned(contextId, school.getId(), teacher.getUid());
        // One micro-precision timestamp for the context and its children, so restore can match them exactly
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        ctx.setDeletedAt(now);
        localContextRepo.save(ctx);
        if (documentRepository != null) {
            documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(
                            ctx.getContextId(), EntityType.CONTEXT, false)
                    .forEach(doc -> doc.setDeletedAt(now));
        }
        contextCascadeSoftDeleter.softDeleteChildren(ctx, now);
        log.info("Teacher {} soft-deleted local context {}", teacher.getUid(), ctx.getContextId());
    }

    @Override
    @Transactional(readOnly = true)
    public LocalContentResponse getLocalContextById(String contextId, UserPrincipal principal) {
        School school = resolveSchool(principal);
        UUID teacherId = resolveUserId(principal);

        HistoricalContext ctx = requireLocalContext(UUID.fromString(contextId), school.getId());

        // CLASS_ONLY: only owner teacher can see it
        if (ctx.getContentScope() == ContentScope.CLASS_ONLY
                && !ctx.getCreatedBy().getUid().equals(teacherId)) {
            throw new ForbiddenException(MSG11);
        }
        return mapContextToResponse(ctx);
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<LocalContentResponse> getLocalContexts(String search, String status, int page, int size, UserPrincipal principal) {
        School school = resolveSchool(principal);
        UUID teacherId = resolveUserId(principal);
        Pageable pageable = PageRequest.of(Math.max(page - 1, 0), size, Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<HistoricalContext> pageResult = localContextRepo.findVisibleToTeacher(
                school.getId(), teacherId, normalize(search), pageable);

        Page<LocalContentResponse> mapped = mapContextPage(pageResult);
        if (status != null && !status.isBlank()) {
            List<LocalContentResponse> filtered = mapped.getContent().stream()
                    .filter(r -> r.getStatus() != null && r.getStatus().name().equalsIgnoreCase(status))
                    .collect(Collectors.toList());
            return buildPageFromList(filtered, page, size);
        }
        return buildPage(mapped);
    }

    // ══════════════════════════════════════════════════════════════════════════
    // TEACHER — Character
    // ══════════════════════════════════════════════════════════════════════════

    @Override
    @Transactional
    public LocalContentResponse createLocalCharacter(CreateLocalCharacterRequest req, UserPrincipal principal) {
        School school = resolveSchool(principal);
        if (!Boolean.TRUE.equals(school.getLocalHistoryPolicyAccepted())) {
            throw new InvalidRequestException("Trường chưa xác nhận cam kết nội dung do giáo viên soạn. Vui lòng nhờ Quản trị viên trường đăng nhập và xác nhận trước.");
        }
        User teacher = resolveUser(principal);

        boolean publish = req.getIsPublished() != null ? req.getIsPublished() : true;

        Character character = Character.builder()
                .name(req.getName())
                .title(req.getTitle())
                .background(req.getBackground())
                .personality(req.getPersonality())
                .voiceId(CharacterVoices.requireSupported(req.getVoiceId()))
                .selfPronoun(CharacterPronouns.normalize(req.getSelfPronoun()))
                .addressPronoun(CharacterPronouns.normalize(req.getAddressPronoun()))
                .imageUrl(req.getImageUrl())
                .modelUrl(req.getModelUrl())
                .bornYear(req.getBornYear())
                .bornMonth(req.getBornMonth())
                .bornDay(req.getBornDay())
                .isBornBc(req.getIsBornBc() != null ? req.getIsBornBc() : false)
                .deathYear(req.getDeathYear())
                .deathMonth(req.getDeathMonth())
                .deathDay(req.getDeathDay())
                .isDeathBc(req.getIsDeathBc() != null ? req.getIsDeathBc() : false)
                .isPublished(publish)
                .contentStatus(publish ? ContentStatus.ACTIVE : ContentStatus.DRAFT)
                .approvedBy(publish ? teacher : null)
                .school(school)
                .contentScope(req.getContentScope() != null ? req.getContentScope() : ContentScope.CLASS_ONLY)
                .createdBy(teacher)
                .build();

        // Link to historical contexts of the same school only (prevent cross-tenant / global linking)
        if (req.getContextIds() != null && !req.getContextIds().isEmpty()) {
            for (String ctxId : req.getContextIds()) {
                HistoricalContext hc = requireLocalContext(UUID.fromString(ctxId), school.getId());
                character.getHistoricalContexts().add(hc);
            }
        }

        Character saved = localCharacterRepo.save(character);
        saveClassAssignments(saved.getCharacterId(), EntityType.CHARACTER, req.getClassIds(), teacher.getUid(), school.getId());
        log.info("Teacher {} created local character {} (scope={}, published={}) for school {}",
                teacher.getUid(), saved.getCharacterId(), saved.getContentScope(), saved.getIsPublished(), school.getId());
        return mapCharacterToResponse(saved);
    }

    @Override
    @Transactional
    public LocalContentResponse updateLocalCharacter(String characterId, UpdateLocalCharacterRequest req, UserPrincipal principal) {
        School school = resolveSchool(principal);
        User teacher = resolveUser(principal);
        Character character = findLocalCharacterOwned(characterId, school.getId(), teacher.getUid());
        // Contexts linked before this update: unlinking one of them may hide the character from its story.
        Set<HistoricalContext> touchedContexts = new HashSet<>(character.getHistoricalContexts());

        if (StringUtils.hasText(req.getName()))        character.setName(req.getName());
        if (StringUtils.hasText(req.getBackground()))  character.setBackground(req.getBackground());
        if (StringUtils.hasText(req.getTitle()))       character.setTitle(req.getTitle());
        if (StringUtils.hasText(req.getPersonality())) character.setPersonality(req.getPersonality());
        if (req.getVoiceId() != null) character.setVoiceId(CharacterVoices.requireSupported(req.getVoiceId()));
        if (req.getSelfPronoun() != null) character.setSelfPronoun(CharacterPronouns.normalize(req.getSelfPronoun()));
        if (req.getAddressPronoun() != null) character.setAddressPronoun(CharacterPronouns.normalize(req.getAddressPronoun()));
        if (StringUtils.hasText(req.getImageUrl()))    character.setImageUrl(req.getImageUrl());
        if (StringUtils.hasText(req.getModelUrl()))    character.setModelUrl(req.getModelUrl());
        if (req.getBornYear() != null)                 character.setBornYear(req.getBornYear());
        if (req.getBornMonth() != null)                character.setBornMonth(req.getBornMonth());
        if (req.getBornDay() != null)                  character.setBornDay(req.getBornDay());
        if (req.getIsBornBc() != null)                 character.setIsBornBc(req.getIsBornBc());
        if (req.getDeathYear() != null)                character.setDeathYear(req.getDeathYear());
        if (req.getDeathMonth() != null)               character.setDeathMonth(req.getDeathMonth());
        if (req.getDeathDay() != null)                 character.setDeathDay(req.getDeathDay());
        if (req.getIsDeathBc() != null)                character.setIsDeathBc(req.getIsDeathBc());

        if (req.getIsPublished() != null) {
            character.setIsPublished(req.getIsPublished());
            character.setContentStatus(req.getIsPublished() ? ContentStatus.ACTIVE : ContentStatus.DRAFT);
            character.setApprovedBy(req.getIsPublished() ? teacher : null);
        }

        if (req.getContentScope() != null) {
            character.setContentScope(req.getContentScope());
        }

        // Update linked contexts — every target context must belong to the same school
        if (req.getContextIds() != null) {
            character.getHistoricalContexts().clear();
            for (String ctxId : req.getContextIds()) {
                HistoricalContext hc = requireLocalContext(UUID.fromString(ctxId), school.getId());
                character.getHistoricalContexts().add(hc);
            }
        }

        if (req.getClassIds() != null) {
            saveClassAssignments(character.getCharacterId(), EntityType.CHARACTER, req.getClassIds(), teacher.getUid(), school.getId());
        }
        if (req.getIsPublished() != null || req.getContentScope() != null || req.getClassIds() != null) {
            ensureAssignedClassesKeepAccess(character);
        }

        Character saved = localCharacterRepo.save(character);
        touchedContexts.addAll(saved.getHistoricalContexts());
        draftStoriesHiding(saved, touchedContexts);
        log.info("Teacher {} updated local character {}", teacher.getUid(), saved.getCharacterId());
        return mapCharacterToResponse(saved);
    }

    @Override
    @Transactional
    public void deleteLocalCharacter(String characterId, UserPrincipal principal) {
        School school = resolveSchool(principal);
        User teacher = resolveUser(principal);
        Character character = findLocalCharacterOwned(characterId, school.getId(), teacher.getUid());
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
        character.setDeletedAt(now);
        localCharacterRepo.save(character);
        if (documentRepository != null) {
            documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(
                            character.getCharacterId(), EntityType.CHARACTER, false)
                    .forEach(doc -> doc.setDeletedAt(now));
        }
        if (chatSessionRepository != null) {
            chatSessionRepository.findByCharacter_CharacterIdAndDeletedAtIsNull(character.getCharacterId())
                    .forEach(session -> {
                        session.setDeletedAt(now);
                        if (session.getMessages() != null) {
                            session.getMessages().stream()
                                    .filter(m -> m.getDeletedAt() == null)
                                    .forEach(m -> m.setDeletedAt(now));
                        }
                    });
        }
        if (cascadeSoftDeleteHelper != null) {
            cascadeSoftDeleteHelper.softDeleteAssignmentsByTypeAndTarget(
                    com.historytalk.entity.enums.AssignmentType.AI_CHAT_ROLEPLAY,
                    character.getCharacterId(),
                    now);
        }
        draftStoriesHiding(character, character.getHistoricalContexts());
        log.info("Teacher {} soft-deleted local character {}", teacher.getUid(), character.getCharacterId());
    }

    @Override
    @Transactional(readOnly = true)
    public LocalContentResponse getLocalCharacterById(String characterId, UserPrincipal principal) {
        School school = resolveSchool(principal);
        UUID teacherId = resolveUserId(principal);

        Character character = requireLocalCharacter(UUID.fromString(characterId), school.getId());

        if (character.getContentScope() == ContentScope.CLASS_ONLY
                && !character.getCreatedBy().getUid().equals(teacherId)) {
            throw new ForbiddenException(MSG11);
        }
        return mapCharacterToResponse(character);
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<LocalContentResponse> getLocalCharacters(String search, String status, int page, int size, UserPrincipal principal) {
        School school = resolveSchool(principal);
        UUID teacherId = resolveUserId(principal);
        Pageable pageable = PageRequest.of(Math.max(page - 1, 0), size, Sort.by(Sort.Direction.ASC, "name"));

        Page<Character> pageResult = localCharacterRepo.findVisibleToTeacher(
                school.getId(), teacherId, normalize(search), pageable);

        Page<LocalContentResponse> mapped = mapCharacterPage(pageResult);
        if (status != null && !status.isBlank()) {
            List<LocalContentResponse> filtered = mapped.getContent().stream()
                    .filter(r -> r.getStatus() != null && r.getStatus().name().equalsIgnoreCase(status))
                    .collect(Collectors.toList());
            return buildPageFromList(filtered, page, size);
        }
        return buildPage(mapped);
    }

    // ── Teacher: Submit / Publish / Status ──────────────────────────────────────────
    
    @Override
    @Transactional
    public LocalContentResponse submitLocalContext(String contextId, UserPrincipal principal) {
        School school = resolveSchool(principal);
        User teacher = resolveUser(principal);
        HistoricalContext ctx = findLocalContextOwned(contextId, school.getId(), teacher.getUid());
        ensurePublishedNameFree(ctx, teacher, school.getId());

        ctx.setIsPublished(true);
        ctx.setContentStatus(ContentStatus.ACTIVE);
        ctx.setApprovedBy(teacher);
        ctx = localContextRepo.save(ctx);
        log.info("Teacher {} published local context {}", teacher.getUid(), ctx.getContextId());
        return mapContextToResponse(ctx);
    }

    @Override
    @Transactional
    public LocalContentResponse submitLocalCharacter(String characterId, UserPrincipal principal) {
        School school = resolveSchool(principal);
        User teacher = resolveUser(principal);
        Character c = findLocalCharacterOwned(characterId, school.getId(), teacher.getUid());

        c.setIsPublished(true);
        c.setContentStatus(ContentStatus.ACTIVE);
        c.setApprovedBy(teacher);
        Character saved = localCharacterRepo.save(c);
        log.info("Teacher {} published local character {}", teacher.getUid(), saved.getCharacterId());
        return mapCharacterToResponse(saved);
    }

    @Override
    @Transactional
    public LocalContentResponse updateLocalContextStatus(String contextId, UpdateLocalContentStatusRequest req, UserPrincipal principal) {
        School school = resolveSchool(principal);
        User teacher = resolveUser(principal);
        HistoricalContext ctx = findLocalContextOwned(contextId, school.getId(), teacher.getUid());

        if (req.getStatus() == ContentStatus.ACTIVE) {
            ensurePublishedNameFree(ctx, teacher, school.getId());
        }
        applyStatus(ctx, req.getStatus(), req.getNote(), teacher);
        ensureAssignedClassesKeepAccess(ctx);
        ctx = localContextRepo.save(ctx);
        log.info("Teacher {} set local context {} to status={}", teacher.getUid(), ctx.getContextId(), req.getStatus());
        return mapContextToResponse(ctx);
    }

    @Override
    @Transactional
    public LocalContentResponse updateLocalCharacterStatus(String characterId, UpdateLocalContentStatusRequest req, UserPrincipal principal) {
        School school = resolveSchool(principal);
        User teacher = resolveUser(principal);
        Character character = findLocalCharacterOwned(characterId, school.getId(), teacher.getUid());

        applyStatus(character, req.getStatus(), req.getNote(), teacher);
        ensureAssignedClassesKeepAccess(character);
        Character saved = localCharacterRepo.save(character);
        draftStoriesHiding(saved, saved.getHistoricalContexts());
        log.info("Teacher {} set local character {} to status={}", teacher.getUid(), saved.getCharacterId(), req.getStatus());
        return mapCharacterToResponse(saved);
    }

    // ══════════════════════════════════════════════════════════════════════════
    // SCHOOL ADMIN — Review Panel
    // ══════════════════════════════════════════════════════════════════════════

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<LocalContentResponse> getSchoolLocalContexts(
            String search, String scopeStr, String status, int page, int size, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        ContentScope scope = parseScope(scopeStr);
        Pageable pageable = PageRequest.of(Math.max(page - 1, 0), size, Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<HistoricalContext> pageResult = localContextRepo.findAllBySchool(
                schoolId, normalize(search), scope, pageable);
        Page<LocalContentResponse> mappedCtx = mapContextPage(pageResult);
        if (status != null && !status.isBlank()) {
            List<LocalContentResponse> filtered = mappedCtx.getContent().stream()
                    .filter(r -> r.getStatus() != null && r.getStatus().name().equalsIgnoreCase(status))
                    .collect(Collectors.toList());
            return buildPageFromList(filtered, page, size);
        }
        return buildPage(mappedCtx);
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<LocalContentResponse> getSchoolLocalCharacters(
            String search, String scopeStr, String status, int page, int size, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        ContentScope scope = parseScope(scopeStr);
        Pageable pageable = PageRequest.of(Math.max(page - 1, 0), size, Sort.by(Sort.Direction.ASC, "name"));

        Page<Character> pageResult = localCharacterRepo.findAllBySchool(
                schoolId, normalize(search), scope, pageable);
        Page<LocalContentResponse> mappedChar = mapCharacterPage(pageResult);
        if (status != null && !status.isBlank()) {
            List<LocalContentResponse> filtered = mappedChar.getContent().stream()
                    .filter(r -> r.getStatus() != null && r.getStatus().name().equalsIgnoreCase(status))
                    .collect(Collectors.toList());
            return buildPageFromList(filtered, page, size);
        }
        return buildPage(mappedChar);
    }

    @Override
    @Transactional
    public LocalContentResponse approveLocalContext(String contextId, UpdateLocalContentStatusRequest req, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        User admin = resolveUser(principal);

        HistoricalContext ctx = requireLocalContext(UUID.fromString(contextId), schoolId);

        applyStatus(ctx, req.getStatus(), req.getNote(), admin);
        ensureAssignedClassesKeepAccess(ctx);
        ctx = localContextRepo.save(ctx);
        log.info("School Admin {} set local context {} to status={}", admin.getUid(), ctx.getContextId(), req.getStatus());
        return mapContextToResponse(ctx);
    }

    @Override
    @Transactional
    public LocalContentResponse approveLocalCharacter(String characterId, UpdateLocalContentStatusRequest req, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        User admin = resolveUser(principal);

        Character character = requireLocalCharacter(UUID.fromString(characterId), schoolId);

        applyStatus(character, req.getStatus(), req.getNote(), admin);
        ensureAssignedClassesKeepAccess(character);
        Character saved = localCharacterRepo.save(character);
        draftStoriesHiding(saved, saved.getHistoricalContexts());
        log.info("School Admin {} set local character {} to status={}", admin.getUid(), saved.getCharacterId(), req.getStatus());
        return mapCharacterToResponse(saved);
    }

    // ══════════════════════════════════════════════════════════════════════════
    // STUDENT — Published content detail
    // ══════════════════════════════════════════════════════════════════════════

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<LocalContentResponse> getStudentPublishedLocalContexts(
            String search, String classId, int page, int size, UserPrincipal principal) {
        School school = resolveSchool(principal);
        UUID studentId = resolveUserId(principal);
        Pageable pageable = PageRequest.of(Math.max(page - 1, 0), size, Sort.by(Sort.Direction.DESC, "createdAt"));

        List<UUID> targetClassIds = resolveStudentClassIds(studentId, classId);

        boolean hasClasses = !targetClassIds.isEmpty();
        List<UUID> safeClassIds = hasClasses ? targetClassIds : List.of(UUID.randomUUID());

        Page<HistoricalContext> pageResult = localContextRepo.findVisibleToStudent(
                school.getId(), hasClasses, safeClassIds, normalize(search), pageable);

        return buildPage(mapContextPage(pageResult));
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<LocalContentResponse> getStudentPublishedLocalCharacters(
            String search, String classId, int page, int size, UserPrincipal principal) {
        School school = resolveSchool(principal);
        UUID studentId = resolveUserId(principal);
        Pageable pageable = PageRequest.of(Math.max(page - 1, 0), size, Sort.by(Sort.Direction.ASC, "name"));

        List<UUID> targetClassIds = resolveStudentClassIds(studentId, classId);

        boolean hasClasses = !targetClassIds.isEmpty();
        List<UUID> safeClassIds = hasClasses ? targetClassIds : List.of(UUID.randomUUID());

        Page<Character> pageResult = localCharacterRepo.findVisibleToStudent(
                school.getId(), hasClasses, safeClassIds, normalize(search), pageable);

        return buildPage(mapCharacterPage(pageResult));
    }

    @Override
    @Transactional(readOnly = true)
    public LocalContentResponse getPublishedLocalContextById(String contextId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        UUID studentId = resolveUserId(principal);

        HistoricalContext ctx = requireLocalContext(UUID.fromString(contextId), schoolId);
        if (!Boolean.TRUE.equals(ctx.getIsPublished()) || ctx.getDeletedAt() != null) {
            throw new ResourceNotFoundException("Nội dung chưa được xuất bản");
        }

        // If CLASS_ONLY, student must be enrolled in one of the assigned classes
        if (ctx.getContentScope() == ContentScope.CLASS_ONLY) {
            List<UUID> assignedClasses = classLocalContentRepo
                    .findClassIdsByEntityIdAndEntityType(ctx.getContextId(), EntityType.CONTEXT);
            List<UUID> studentClasses = classStudentRepository.findActiveClassroomsByStudentUid(studentId)
                    .stream()
                    .map(com.historytalk.entity.classroom.Classroom::getId)
                    .toList();
            boolean hasAccess = assignedClasses.stream().anyMatch(studentClasses::contains);
            if (!hasAccess) {
                throw new ForbiddenException(MSG11);
            }
        }

        return mapContextToResponse(ctx);
    }

    @Override
    @Transactional(readOnly = true)
    public LocalContentResponse getPublishedLocalCharacterById(String characterId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        UUID studentId = resolveUserId(principal);

        Character c = requireLocalCharacter(UUID.fromString(characterId), schoolId);
        if (!Boolean.TRUE.equals(c.getIsPublished()) || c.getDeletedAt() != null) {
            throw new ResourceNotFoundException("Nội dung chưa được xuất bản");
        }

        // If CLASS_ONLY, student must be enrolled in one of the assigned classes
        if (c.getContentScope() == ContentScope.CLASS_ONLY) {
            List<UUID> assignedClasses = classLocalContentRepo
                    .findClassIdsByEntityIdAndEntityType(c.getCharacterId(), EntityType.CHARACTER);
            List<UUID> studentClasses = classStudentRepository.findActiveClassroomsByStudentUid(studentId)
                    .stream()
                    .map(com.historytalk.entity.classroom.Classroom::getId)
                    .toList();
            boolean hasAccess = assignedClasses.stream().anyMatch(studentClasses::contains);
            if (!hasAccess) {
                throw new ForbiddenException(MSG11);
            }
        }

        return mapCharacterToResponse(c);
    }

    // ══════════════════════════════════════════════════════════════════════════
    // Private helpers
    // ══════════════════════════════════════════════════════════════════════════

    /** Local context of the given school; another school's content is refused with MSG11, a missing one is 404. */
    private HistoricalContext requireLocalContext(UUID contextId, UUID schoolId) {
        return localContextRepo.findByIdAndSchool(contextId, schoolId)
                .orElseThrow(() -> localContextRepo.findById(contextId)
                        .filter(other -> other.getSchool() != null && other.getDeletedAt() == null)
                        .isPresent()
                        ? new ForbiddenException(MSG11)
                        : new ResourceNotFoundException("Không tìm thấy bối cảnh địa phương"));
    }

    /** Local character of the given school; another school's content is refused with MSG11, a missing one is 404. */
    private Character requireLocalCharacter(UUID characterId, UUID schoolId) {
        return localCharacterRepo.findByIdAndSchool(characterId, schoolId)
                .orElseThrow(() -> localCharacterRepo.findById(characterId)
                        .filter(other -> other.getSchool() != null && other.getDeletedAt() == null)
                        .isPresent()
                        ? new ForbiddenException(MSG11)
                        : new ResourceNotFoundException("Không tìm thấy nhân vật địa phương"));
    }

    private void applyStatus(HistoricalContext ctx, ContentStatus status, String note, User admin) {
        ctx.setContentStatus(status);
        if (note != null) ctx.setReviewNote(note);
        switch (status) {
            case ACTIVE -> {
                ctx.setIsPublished(true);
                ctx.setApprovedBy(admin);
                ctx.setDeletedAt(null);
            }
            case DRAFT -> {
                ctx.setIsPublished(false);
                ctx.setApprovedBy(null);
            }
            case INACTIVE -> {
                ctx.setIsPublished(false);
                // Keep approvedBy for audit trail
            }
            case PENDING_REVIEW -> {
                ctx.setIsPublished(false);
                // No admin action, status just recorded
            }
        }
    }

    private void applyStatus(Character character, ContentStatus status, String note, User admin) {
        character.setContentStatus(status);
        if (note != null) character.setReviewNote(note);
        switch (status) {
            case ACTIVE -> {
                character.setIsPublished(true);
                character.setApprovedBy(admin);
                character.setDeletedAt(null);
            }
            case DRAFT -> {
                character.setIsPublished(false);
                character.setApprovedBy(null);
            }
            case INACTIVE -> {
                character.setIsPublished(false);
            }
            case PENDING_REVIEW -> {
                character.setIsPublished(false);
            }
        }
    }

    /**
     * Helper: replace classroom assignments for a local content item.
     * Every class must be an active classroom of the teacher's school, otherwise CLASS_ONLY
     * content could be pointed at classes of another institution.
     */
    private void saveClassAssignments(UUID entityId, EntityType entityType, List<String> classIds, UUID teacherId, UUID schoolId) {
        if (classIds == null) return;
        if (classIds.isEmpty()) {
            // No class left (e.g. switched to school-wide): drop the old rows instead of keeping stale classes.
            classLocalContentRepo.deleteByEntityIdAndEntityType(entityId, entityType);
            return;
        }
        List<UUID> classUuids = classIds.stream()
                .map(this::parseClassId)
                .distinct()
                .toList();
        for (UUID classUuid : classUuids) {
            if (classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classUuid, schoolId).isEmpty()) {
                throw new InvalidRequestException("Lớp học không tồn tại hoặc không thuộc trường của bạn: " + classUuid);
            }
        }
        classLocalContentRepo.deleteByEntityIdAndEntityType(entityId, entityType);
        classUuids.stream()
                .map(classUuid -> ClassLocalContent.builder()
                        .entityId(entityId)
                        .entityType(entityType)
                        .classId(classUuid)
                        .assignedBy(teacherId)
                        .build())
                .forEach(classLocalContentRepo::save);
    }

    private Set<UUID> parseClassIds(List<String> classIds) {
        return classIds == null ? Set.of() : classIds.stream().map(this::parseClassId).collect(Collectors.toSet());
    }

    private Set<UUID> contextClassIds(UUID contextId) {
        return new HashSet<>(classLocalContentRepo.findClassIdsByEntityIdAndEntityType(contextId, EntityType.CONTEXT));
    }

    /**
     * Refuses a context name its own teacher already uses in the same scope: another CLASS_ONLY context sharing a
     * class, or another SCHOOL_WIDE one. The two scopes never conflict with each other. Drafts count too, unless {@code publishedOnly}. Other teachers' contexts
     * never conflict. The teacher's row is locked so that two concurrent requests cannot both pass.
     */
    private void ensureContextNameFree(UUID selfId, String name, ContentScope scope, Set<UUID> classIds,
                                       boolean publishedOnly, User teacher, UUID schoolId) {
        if (scope == ContentScope.CLASS_ONLY && classIds.isEmpty()) {
            return;
        }
        userRepository.findByIdForUpdate(teacher.getUid());
        List<UUID> sameName = localContextRepo.findLiveByCreatorAndScope(schoolId, teacher.getUid(), scope).stream()
                .filter(other -> !other.getContextId().equals(selfId))
                .filter(other -> !publishedOnly || Boolean.TRUE.equals(other.getIsPublished()))
                .filter(other -> ContentNames.same(other.getName(), name))
                .map(HistoricalContext::getContextId)
                .toList();
        if (sameName.isEmpty()) {
            return;
        }
        if (scope == ContentScope.SCHOOL_WIDE) {
            throw new DataConflictException("Trùng tên: bạn đã có sự kiện lịch sử \"" + name
                    + "\" ở phạm vi toàn trường nên chưa lưu hoặc chuyển được.");
        }
        classLocalContentRepo.findByEntityIdInAndEntityType(sameName, EntityType.CONTEXT).stream()
                .map(ClassLocalContent::getClassId)
                .filter(classIds::contains)
                .findFirst()
                .ifPresent(classId -> {
                    String className = classroomRepository.findByIdAndSchoolIdAndDeletedAtIsNull(classId, schoolId)
                            .map(classroom -> "lớp " + classroom.getClassName())
                            .orElse("lớp đã chọn");
                    throw new DataConflictException("Trùng tên: bạn đã có sự kiện lịch sử \"" + name + "\" cho " + className
                            + " nên chưa lưu hoặc chuyển được.");
                });
    }

    /** Only a new name, scope or class can create a duplicate, so older duplicates stay editable otherwise. */
    private void ensureContextNameFreeAfterUpdate(HistoricalContext ctx, UpdateLocalContextRequest req, User teacher, UUID schoolId) {
        String name = StringUtils.hasText(req.getName()) ? req.getName() : ctx.getName();
        ContentScope scope = req.getContentScope() != null ? req.getContentScope() : ctx.getContentScope();
        boolean renamed = !ContentNames.same(name, ctx.getName());
        boolean publishing = Boolean.TRUE.equals(req.getIsPublished()) && !Boolean.TRUE.equals(ctx.getIsPublished());
        if (!renamed && !publishing && req.getContentScope() == null && req.getClassIds() == null) {
            return;
        }
        Set<UUID> current = contextClassIds(ctx.getContextId());
        Set<UUID> classIds = req.getClassIds() != null ? parseClassIds(req.getClassIds()) : current;
        if (renamed || scope != ctx.getContentScope() || !current.containsAll(classIds)) {
            ensureContextNameFree(ctx.getContextId(), ContentNames.clean(name), scope, classIds, false, teacher, schoolId);
        } else if (publishing) {
            ensureContextNameFree(ctx.getContextId(), ContentNames.clean(name), scope, classIds, true, teacher, schoolId);
        }
    }

    /** Publishing a duplicate made before names were checked would show students the same event twice. */
    private void ensurePublishedNameFree(HistoricalContext ctx, User teacher, UUID schoolId) {
        if (!Boolean.TRUE.equals(ctx.getIsPublished())) {
            ensureContextNameFree(ctx.getContextId(), ctx.getName(), ctx.getContentScope(), contextClassIds(ctx.getContextId()),
                    true, teacher, schoolId);
        }
    }

    private UUID parseClassId(String classId) {
        try {
            return UUID.fromString(classId.trim());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new InvalidRequestException("classId không hợp lệ: " + classId);
        }
    }

    /**
     * Classes a student may filter local content by. A {@code classId} the student is not actively
     * enrolled in is rejected — otherwise any student could read another class's CLASS_ONLY content.
     */
    private List<UUID> resolveStudentClassIds(UUID studentId, String classId) {
        List<UUID> enrolled = classStudentRepository.findActiveClassroomsByStudentUid(studentId)
                .stream()
                .map(com.historytalk.entity.classroom.Classroom::getId)
                .toList();
        if (!StringUtils.hasText(classId)) {
            return enrolled;
        }
        UUID requested = parseClassId(classId);
        if (!enrolled.contains(requested)) {
            throw new ForbiddenException("Bạn không thuộc lớp học này");
        }
        return List.of(requested);
    }

    private void assertCreatedBy(User createdBy, UUID teacherId) {
        if (createdBy == null || !createdBy.getUid().equals(teacherId)) {
            throw new ForbiddenException(MSG11);
        }
    }

    /**
     * Polymorphic rows (class assignments, media metadata) have no FK to the content table,
     * so they are removed explicitly before a hard delete to avoid orphans.
     */
    private void cleanUpLocalContentLinks(UUID entityId, EntityType entityType) {
        classLocalContentRepo.deleteByEntityIdAndEntityType(entityId, entityType);
        for (var media : mediaMetadataRepository.findAllByEntityTypeAndEntityId(entityType, entityId)) {
            if (supabaseDocumentStorageService != null) {
                try {
                    supabaseDocumentStorageService.deleteFile(media.getStoragePath());
                } catch (RuntimeException ex) {
                    log.warn("Could not delete media file {}: {}", media.getStoragePath(), ex.getMessage());
                }
            }
            mediaMetadataRepository.delete(media);
        }
    }

    private HistoricalContext findLocalContextOwned(String contextId, UUID schoolId, UUID teacherId) {
        HistoricalContext ctx = requireLocalContext(UUID.fromString(contextId), schoolId);
        if (!ctx.getCreatedBy().getUid().equals(teacherId)) {
            throw new ForbiddenException(MSG11);
        }
        return ctx;
    }

    private Character findLocalCharacterOwned(String characterId, UUID schoolId, UUID teacherId) {
        Character c = requireLocalCharacter(UUID.fromString(characterId), schoolId);
        if (!c.getCreatedBy().getUid().equals(teacherId)) {
            throw new ForbiddenException(MSG11);
        }
        return c;
    }

    private UserPrincipal resolvePrincipal(UserPrincipal principal) {
        if (principal != null && principal.getSchoolId() != null) {
            return principal;
        }
        String userId = SecurityUtils.getUserId();
        if (userId == null) {
            if (principal != null) {
                return principal;
            }
            throw new UnauthorizedException("Vui lòng đăng nhập để thực hiện thao tác");
        }
        User user = userRepository.findById(UUID.fromString(userId))
                .orElseThrow(() -> new UnauthorizedException("Không tìm thấy thông tin tài khoản người dùng"));
        return new UserPrincipal(user);
    }

    private UUID resolveUserId(UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        return UUID.fromString(userPrincipal.getUid());
    }

    private School resolveSchool(UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        if (userPrincipal.getSchoolId() == null) {
            throw new InvalidRequestException("Tài khoản chưa được liên kết với trường học");
        }
        return schoolRepository.findById(userPrincipal.getSchoolId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy trường học"));
    }

    private UUID resolveSchoolId(UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        if (userPrincipal.getSchoolId() == null) {
            throw new InvalidRequestException("Tài khoản chưa được liên kết với trường học");
        }
        return userPrincipal.getSchoolId();
    }

    private User resolveUser(UserPrincipal principal) {
        UserPrincipal userPrincipal = resolvePrincipal(principal);
        return userRepository.findById(UUID.fromString(userPrincipal.getUid()))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng"));
    }

    private ContentScope parseScope(String scopeStr) {
        if (scopeStr == null || scopeStr.isBlank()) return null;
        try {
            return ContentScope.valueOf(scopeStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("Giá trị phạm vi (scope) không hợp lệ: " + scopeStr);
        }
    }

    private String normalize(String s) {
        return (s == null || s.isBlank()) ? "" : s.trim();
    }

    private <T> PaginatedResponse<T> buildPage(Page<T> page) {
        return PaginatedResponse.<T>builder()
                .content(page.getContent())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .currentPage(page.getNumber() + 1)
                .pageSize(page.getSize())
                .hasNext(page.hasNext())
                .hasPrevious(page.hasPrevious())
                .build();
    }

    /** Build a PaginatedResponse from a pre-filtered in-memory list. */
    private <T> PaginatedResponse<T> buildPageFromList(List<T> list, int requestedPage, int requestedSize) {
        int total = list.size();
        int totalPages = requestedSize > 0 ? (int) Math.ceil((double) total / requestedSize) : 1;
        return PaginatedResponse.<T>builder()
                .content(list)
                .totalElements((long) total)
                .totalPages(totalPages)
                .currentPage(requestedPage)
                .pageSize(requestedSize)
                .hasNext(requestedPage < totalPages)
                .hasPrevious(requestedPage > 1)
                .build();
    }

    // ── Mapper: HistoricalContext → LocalContentResponse ─────────────────────

    private Page<LocalContentResponse> mapContextPage(Page<HistoricalContext> page) {
        if (page.isEmpty()) {
            return page.map(ctx -> mapContextToResponse(ctx, List.of()));
        }
        List<UUID> ids = page.getContent().stream().map(HistoricalContext::getContextId).toList();
        java.util.Map<UUID, List<String>> classIdsByEntityId = classLocalContentRepo
                .findByEntityIdInAndEntityType(ids, EntityType.CONTEXT)
                .stream()
                .collect(Collectors.groupingBy(
                        ClassLocalContent::getEntityId,
                        Collectors.mapping(c -> c.getClassId().toString(), Collectors.toList())));
        return page.map(ctx -> mapContextToResponse(ctx, classIdsByEntityId.getOrDefault(ctx.getContextId(), List.of())));
    }

    private Page<LocalContentResponse> mapCharacterPage(Page<Character> page) {
        if (page.isEmpty()) {
            return page.map(c -> mapCharacterToResponse(c, List.of()));
        }
        List<UUID> ids = page.getContent().stream().map(Character::getCharacterId).toList();
        java.util.Map<UUID, List<String>> classIdsByEntityId = classLocalContentRepo
                .findByEntityIdInAndEntityType(ids, EntityType.CHARACTER)
                .stream()
                .collect(Collectors.groupingBy(
                        ClassLocalContent::getEntityId,
                        Collectors.mapping(c -> c.getClassId().toString(), Collectors.toList())));
        return page.map(c -> mapCharacterToResponse(c, classIdsByEntityId.getOrDefault(c.getCharacterId(), List.of())));
    }

    private LocalContentResponse mapContextToResponse(HistoricalContext ctx) {
        List<String> classIds = classLocalContentRepo
                .findClassIdsByEntityIdAndEntityType(ctx.getContextId(), EntityType.CONTEXT)
                .stream().map(UUID::toString).collect(Collectors.toList());
        return mapContextToResponse(ctx, classIds);
    }

    private LocalContentResponse mapContextToResponse(HistoricalContext ctx, List<String> classIds) {
        LocalContentResponse.AuthorInfo createdByInfo = ctx.getCreatedBy() != null
                ? LocalContentResponse.AuthorInfo.builder()
                        .uid(ctx.getCreatedBy().getUid().toString())
                        .userName(ctx.getCreatedBy().getUserName())
                        .fullName(ctx.getCreatedBy().getFullName())
                        .build()
                : null;

        LocalContentResponse.AuthorInfo approvedByInfo = ctx.getApprovedBy() != null
                ? LocalContentResponse.AuthorInfo.builder()
                        .uid(ctx.getApprovedBy().getUid().toString())
                        .userName(ctx.getApprovedBy().getUserName())
                        .fullName(ctx.getApprovedBy().getFullName())
                        .build()
                : null;

        // Prefer stored contentStatus; fall back to derivation for old rows
        ContentStatus status = ctx.getContentStatus() != null
                ? ctx.getContentStatus()
                : (ctx.getDeletedAt() != null ? ContentStatus.INACTIVE
                   : Boolean.TRUE.equals(ctx.getIsPublished()) ? ContentStatus.ACTIVE
                   : ContentStatus.DRAFT);

        return LocalContentResponse.builder()
                .id(ctx.getContextId().toString())
                .type("CONTEXT")
                .name(ctx.getName())
                .description(ctx.getDescription())
                .imageUrl(ctx.getImageUrl())
                .status(status)
                .isPublished(ctx.getIsPublished())
                .contentScope(ctx.getContentScope())
                .reviewNote(ctx.getReviewNote())
                .era(ctx.getEra())
                .category(ctx.getCategory())
                .year(ctx.getYear())
                .startYear(ctx.getStartYear())
                .endYear(ctx.getEndYear())
                .isBC(ctx.getIsBC())
                .location(ctx.getLocation())
                .videoUrl(ctx.getVideoUrl())
                .latitude(ctx.getLatitude())
                .longitude(ctx.getLongitude())
                .battleMap(deserializeJson(ctx.getBattleMap()))
                .storyScript(StoryScripts.visible(deserializeJson(ctx.getStoryScript()),
                        STORY_DRAFT_READERS.contains(SecurityUtils.getRoleName())))
                .classIds(classIds.isEmpty() ? null : classIds)
                .createdBy(createdByInfo)
                .approvedBy(approvedByInfo)
                .schoolId(ctx.getSchool() != null ? ctx.getSchool().getId().toString() : null)
                .schoolName(ctx.getSchool() != null ? ctx.getSchool().getName() : null)
                .createdAt(ctx.getCreatedAt())
                .updatedAt(ctx.getUpdatedAt())
                .build();
    }

    // ── Mapper: Character → LocalContentResponse ──────────────────────────────

    private LocalContentResponse mapCharacterToResponse(Character c) {
        List<String> classIds = classLocalContentRepo
                .findClassIdsByEntityIdAndEntityType(c.getCharacterId(), EntityType.CHARACTER)
                .stream().map(UUID::toString).collect(Collectors.toList());
        return mapCharacterToResponse(c, classIds);
    }

    private LocalContentResponse mapCharacterToResponse(Character c, List<String> classIds) {
        LocalContentResponse.AuthorInfo createdByInfo = c.getCreatedBy() != null
                ? LocalContentResponse.AuthorInfo.builder()
                        .uid(c.getCreatedBy().getUid().toString())
                        .userName(c.getCreatedBy().getUserName())
                        .fullName(c.getCreatedBy().getFullName())
                        .build()
                : null;

        LocalContentResponse.AuthorInfo approvedByInfo = c.getApprovedBy() != null
                ? LocalContentResponse.AuthorInfo.builder()
                        .uid(c.getApprovedBy().getUid().toString())
                        .userName(c.getApprovedBy().getUserName())
                        .fullName(c.getApprovedBy().getFullName())
                        .build()
                : null;

        // Prefer stored contentStatus; fall back to derivation for old rows
        ContentStatus status = c.getContentStatus() != null
                ? c.getContentStatus()
                : (c.getDeletedAt() != null ? ContentStatus.INACTIVE
                   : Boolean.TRUE.equals(c.getIsPublished()) ? ContentStatus.ACTIVE
                   : ContentStatus.DRAFT);

        List<String> contextIds = c.getHistoricalContexts() != null
                ? c.getHistoricalContexts().stream()
                        .map(hc -> hc.getContextId().toString())
                        .collect(Collectors.toList())
                : new ArrayList<>();

        return LocalContentResponse.builder()
                .id(c.getCharacterId().toString())
                .type("CHARACTER")
                .name(c.getName())
                .description(c.getBackground())
                .imageUrl(c.getImageUrl())
                .status(status)
                .isPublished(c.getIsPublished())
                .contentScope(c.getContentScope())
                .reviewNote(c.getReviewNote())
                .title(c.getTitle())
                .personality(c.getPersonality())
                .voiceId(c.getVoiceId())
                .selfPronoun(c.getSelfPronoun())
                .addressPronoun(c.getAddressPronoun())
                .modelUrl(c.getModelUrl())
                .bornYear(c.getBornYear())
                .bornMonth(c.getBornMonth())
                .bornDay(c.getBornDay())
                .isBornBc(c.getIsBornBc())
                .deathYear(c.getDeathYear())
                .deathMonth(c.getDeathMonth())
                .deathDay(c.getDeathDay())
                .isDeathBc(c.getIsDeathBc())
                .contextIds(contextIds.isEmpty() ? null : contextIds)
                .classIds(classIds.isEmpty() ? null : classIds)
                .createdBy(createdByInfo)
                .approvedBy(approvedByInfo)
                .schoolId(c.getSchool() != null ? c.getSchool().getId().toString() : null)
                .schoolName(c.getSchool() != null ? c.getSchool().getName() : null)
                .createdAt(c.getCreatedAt())
                .updatedAt(c.getUpdatedAt())
                .build();
    }

    // ══════════════════════════════════════════════════════════════════════════
    // DOCUMENT MANAGEMENT — Local Context & Character
    // ══════════════════════════════════════════════════════════════════════════

    @Override
    @Transactional(readOnly = true)
    public List<HistoricalContextDocumentResponse> getLocalContextDocuments(String contextId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        requireLocalContext(UUID.fromString(contextId), schoolId);
        return documentRepository
                .findByEntityIdAndEntityTypeOrderByUploadDateDesc(UUID.fromString(contextId), EntityType.CONTEXT, false)
                .stream().map(this::mapDocumentToResponse).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public HistoricalContextDocumentResponse addLocalContextDocument(
            String contextId, CreateHistoricalContextDocumentRequest req, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        User teacher = resolveUser(principal);
        HistoricalContext ctx = findLocalContextOwned(contextId, schoolId, teacher.getUid());

        DocumentType type = req.getType() != null ? req.getType() : DocumentType.TEXT;
        Document doc = Document.builder()
                .entityId(ctx.getContextId())
                .entityType(EntityType.CONTEXT)
                .createdBy(teacher)
                .title(req.getTitle())
                .fileUrl(req.getFileUrl())
                .content(req.getContent())
                .documentType(type)
                .build();
        Document saved = documentRepository.save(doc);
        aiServiceClient.processDocumentAsync(saved.getDocId().toString(), saved.getEntityId().toString(), saved.getContent());
        log.info("Teacher {} added document {} to local context {}", teacher.getUid(), saved.getDocId(), contextId);
        return mapDocumentToResponse(saved);
    }

    @Override
    @Transactional
    public HistoricalContextDocumentResponse uploadLocalContextPdfDocument(
            String contextId, org.springframework.web.multipart.MultipartFile file, String title, UserPrincipal principal) {
        if (file == null || file.isEmpty()) {
            throw new InvalidRequestException("File PDF không được để trống");
        }
        UUID schoolId = resolveSchoolId(principal);
        User teacher = resolveUser(principal);
        HistoricalContext ctx = findLocalContextOwned(contextId, schoolId, teacher.getUid());

        String resolvedTitle = StringUtils.hasText(title) ? title.trim()
                : (file.getOriginalFilename() != null ? file.getOriginalFilename() : "Tài liệu PDF");

        String extractedText = "";
        if (pdfExtractionService != null) {
            try {
                var extraction = pdfExtractionService.extractText(file);
                if (extraction != null && StringUtils.hasText(extraction.getRawText())) {
                    extractedText = extraction.getRawText();
                }
            } catch (Exception e) {
                log.warn("Failed to extract text from PDF for context {}: {}", contextId, e.getMessage());
            }
        }
        if (!StringUtils.hasText(extractedText)) {
            extractedText = resolvedTitle;
        }

        Document doc = Document.builder()
                .entityId(ctx.getContextId())
                .entityType(EntityType.CONTEXT)
                .createdBy(teacher)
                .title(resolvedTitle)
                .content(extractedText)
                .fileUrl(file.getOriginalFilename() != null ? file.getOriginalFilename() : "document.pdf")
                .documentType(DocumentType.PDF)
                .build();
        Document saved = documentRepository.save(doc);

        if (supabaseDocumentStorageService != null) {
            try {
                var uploaded = supabaseDocumentStorageService.uploadPdf(EntityType.CONTEXT, ctx.getContextId(), saved.getDocId(), file);
                saved.setFileUrl(uploaded.objectPath());
                saved = documentRepository.save(saved);
            } catch (Exception e) {
                log.warn("Could not upload PDF to Supabase storage (keeping extracted text): {}", e.getMessage());
            }
        }

        aiServiceClient.processDocumentAsync(saved.getDocId().toString(), saved.getEntityId().toString(), saved.getContent());
        log.info("Teacher {} uploaded PDF document {} to local context {}", teacher.getUid(), saved.getDocId(), contextId);
        return mapDocumentToResponse(saved);
    }

    @Override
    @Transactional
    public void deleteLocalContextDocument(String contextId, String docId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        UUID teacherId = resolveUserId(principal);
        requireLocalContext(UUID.fromString(contextId), schoolId);
        Document doc = documentRepository.findById(UUID.fromString(docId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài liệu"));
        if (!doc.getEntityId().equals(UUID.fromString(contextId)) || doc.getEntityType() != EntityType.CONTEXT) {
            throw new ResourceNotFoundException("Tài liệu không thuộc bối cảnh này");
        }
        if (!doc.getCreatedBy().getUid().equals(teacherId)) {
            throw new ForbiddenException(MSG11);
        }
        doc.setDeletedAt(LocalDateTime.now(ZoneOffset.UTC));
        documentRepository.save(doc);
        log.info("Teacher {} soft-deleted document {} from local context {}", teacherId, docId, contextId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<HistoricalContextDocumentResponse> getLocalCharacterDocuments(String characterId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        requireLocalCharacter(UUID.fromString(characterId), schoolId);
        return documentRepository
                .findByEntityIdAndEntityTypeOrderByUploadDateDesc(UUID.fromString(characterId), EntityType.CHARACTER, false)
                .stream().map(this::mapDocumentToResponse).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public HistoricalContextDocumentResponse addLocalCharacterDocument(
            String characterId, CreateHistoricalContextDocumentRequest req, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        User teacher = resolveUser(principal);
        Character character = findLocalCharacterOwned(characterId, schoolId, teacher.getUid());

        DocumentType type = req.getType() != null ? req.getType() : DocumentType.TEXT;
        Document doc = Document.builder()
                .entityId(character.getCharacterId())
                .entityType(EntityType.CHARACTER)
                .createdBy(teacher)
                .title(req.getTitle())
                .fileUrl(req.getFileUrl())
                .content(req.getContent())
                .documentType(type)
                .build();
        Document saved = documentRepository.save(doc);
        aiServiceClient.processDocumentAsync(saved.getDocId().toString(), saved.getEntityId().toString(), saved.getContent());
        log.info("Teacher {} added document {} to local character {}", teacher.getUid(), saved.getDocId(), characterId);
        return mapDocumentToResponse(saved);
    }

    @Override
    @Transactional
    public HistoricalContextDocumentResponse uploadLocalCharacterPdfDocument(
            String characterId, org.springframework.web.multipart.MultipartFile file, String title, UserPrincipal principal) {
        if (file == null || file.isEmpty()) {
            throw new InvalidRequestException("File PDF không được để trống");
        }
        UUID schoolId = resolveSchoolId(principal);
        User teacher = resolveUser(principal);
        Character character = findLocalCharacterOwned(characterId, schoolId, teacher.getUid());

        String resolvedTitle = StringUtils.hasText(title) ? title.trim()
                : (file.getOriginalFilename() != null ? file.getOriginalFilename() : "Tài liệu PDF");

        String extractedText = "";
        if (pdfExtractionService != null) {
            try {
                var extraction = pdfExtractionService.extractText(file);
                if (extraction != null && StringUtils.hasText(extraction.getRawText())) {
                    extractedText = extraction.getRawText();
                }
            } catch (Exception e) {
                log.warn("Failed to extract text from PDF for character {}: {}", characterId, e.getMessage());
            }
        }
        if (!StringUtils.hasText(extractedText)) {
            extractedText = resolvedTitle;
        }

        Document doc = Document.builder()
                .entityId(character.getCharacterId())
                .entityType(EntityType.CHARACTER)
                .createdBy(teacher)
                .title(resolvedTitle)
                .content(extractedText)
                .fileUrl(file.getOriginalFilename() != null ? file.getOriginalFilename() : "document.pdf")
                .documentType(DocumentType.PDF)
                .build();
        Document saved = documentRepository.save(doc);

        if (supabaseDocumentStorageService != null) {
            try {
                var uploaded = supabaseDocumentStorageService.uploadPdf(EntityType.CHARACTER, character.getCharacterId(), saved.getDocId(), file);
                saved.setFileUrl(uploaded.objectPath());
                saved = documentRepository.save(saved);
            } catch (Exception e) {
                log.warn("Could not upload PDF to Supabase storage (keeping extracted text): {}", e.getMessage());
            }
        }

        aiServiceClient.processDocumentAsync(saved.getDocId().toString(), saved.getEntityId().toString(), saved.getContent());
        log.info("Teacher {} uploaded PDF document {} to local character {}", teacher.getUid(), saved.getDocId(), characterId);
        return mapDocumentToResponse(saved);
    }

    @Override
    @Transactional
    public void deleteLocalCharacterDocument(String characterId, String docId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        UUID teacherId = resolveUserId(principal);
        requireLocalCharacter(UUID.fromString(characterId), schoolId);
        Document doc = documentRepository.findById(UUID.fromString(docId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài liệu"));
        if (!doc.getEntityId().equals(UUID.fromString(characterId)) || doc.getEntityType() != EntityType.CHARACTER) {
            throw new ResourceNotFoundException("Tài liệu không thuộc nhân vật này");
        }
        if (!doc.getCreatedBy().getUid().equals(teacherId)) {
            throw new ForbiddenException(MSG11);
        }
        doc.setDeletedAt(LocalDateTime.now(ZoneOffset.UTC));
        documentRepository.save(doc);
        log.info("Teacher {} soft-deleted document {} from local character {}", teacherId, docId, characterId);
    }

    // ── Document Mapper ───────────────────────────────────────────────────────

    private HistoricalContextDocumentResponse mapDocumentToResponse(Document doc) {
        return HistoricalContextDocumentResponse.builder()
                .docId(doc.getDocId().toString())
                .contextId(doc.getEntityId().toString())
                .uid(doc.getCreatedBy() != null ? doc.getCreatedBy().getUid().toString() : null)
                .userName(doc.getCreatedBy() != null ? doc.getCreatedBy().getUserName() : null)
                .title(doc.getTitle())
                .content(doc.getContent())
                .fileUrl(doc.getFileUrl())
                .type(doc.getDocumentType())
                .uploadDate(doc.getUploadedAt())
                .updatedDate(doc.getUpdatedAt())
                .deletedAt(doc.getDeletedAt())
                .build();
    }

    @Override
    @Transactional
    public HistoricalContextDocumentResponse updateLocalContextDocument(
            String contextId, String docId,
            UpdateHistoricalContextDocumentRequest req,
            UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        UUID teacherId = resolveUserId(principal);
        requireLocalContext(UUID.fromString(contextId), schoolId);
        Document doc = documentRepository.findById(UUID.fromString(docId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài liệu"));
        if (!doc.getEntityId().equals(UUID.fromString(contextId)) || doc.getEntityType() != EntityType.CONTEXT) {
            throw new ResourceNotFoundException("Tài liệu không thuộc bối cảnh này");
        }
        if (!doc.getCreatedBy().getUid().equals(teacherId)) {
            throw new UnauthorizedException("Bạn chỉ có thể chỉnh sửa tài liệu do mình tải lên");
        }

        if (StringUtils.hasText(req.getTitle())) {
            doc.setTitle(req.getTitle());
        }
        if (req.getFileUrl() != null) {
            doc.setFileUrl(req.getFileUrl());
        }
        if (req.getType() != null) {
            doc.setDocumentType(req.getType());
        }
        boolean contentChanged = false;
        if (StringUtils.hasText(req.getContent())) {
            var processor = documentProcessorFactory.getStrategy(doc.getDocumentType());
            doc.setContent(processor.processContent(req.getContent()));
            contentChanged = true;
        }
        Document saved = documentRepository.save(doc);
        if (contentChanged) {
            aiServiceClient.processDocumentAsync(saved.getDocId().toString(), saved.getEntityId().toString(), saved.getContent());
        }
        log.info("Teacher {} updated document {} for local context {}", teacherId, docId, contextId);
        return mapDocumentToResponse(saved);
    }

    @Override
    @Transactional
    public HistoricalContextDocumentResponse updateLocalCharacterDocument(
            String characterId, String docId,
            UpdateHistoricalContextDocumentRequest req,
            UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        UUID teacherId = resolveUserId(principal);
        requireLocalCharacter(UUID.fromString(characterId), schoolId);
        Document doc = documentRepository.findById(UUID.fromString(docId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tài liệu"));
        if (!doc.getEntityId().equals(UUID.fromString(characterId)) || doc.getEntityType() != EntityType.CHARACTER) {
            throw new ResourceNotFoundException("Tài liệu không thuộc nhân vật này");
        }
        if (!doc.getCreatedBy().getUid().equals(teacherId)) {
            throw new UnauthorizedException("Bạn chỉ có thể chỉnh sửa tài liệu do mình tải lên");
        }

        if (StringUtils.hasText(req.getTitle())) {
            doc.setTitle(req.getTitle());
        }
        if (req.getFileUrl() != null) {
            doc.setFileUrl(req.getFileUrl());
        }
        if (req.getType() != null) {
            doc.setDocumentType(req.getType());
        }
        boolean contentChanged = false;
        if (StringUtils.hasText(req.getContent())) {
            var processor = documentProcessorFactory.getStrategy(doc.getDocumentType());
            doc.setContent(processor.processContent(req.getContent()));
            contentChanged = true;
        }
        Document saved = documentRepository.save(doc);
        if (contentChanged) {
            aiServiceClient.processDocumentAsync(saved.getDocId().toString(), saved.getEntityId().toString(), saved.getContent());
        }
        log.info("Teacher {} updated document {} for local character {}", teacherId, docId, characterId);
        return mapDocumentToResponse(saved);
    }

    // ── Dynamic Context-Character Linking ────────────────────────────────────

    @Override
    @Transactional
    public void linkCharacterToContext(String characterId, String contextId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        User teacher = resolveUser(principal);
        Character character = findLocalCharacterOwned(characterId, schoolId, teacher.getUid());
        HistoricalContext context = requireLocalContext(UUID.fromString(contextId), schoolId);

        if (!character.getHistoricalContexts().contains(context)) {
            character.getHistoricalContexts().add(context);
            localCharacterRepo.save(character);
            log.info("Teacher {} linked local character {} to context {}", teacher.getUid(), characterId, contextId);
        }
    }

    @Override
    @Transactional
    public void unlinkCharacterFromContext(String characterId, String contextId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        User teacher = resolveUser(principal);
        Character character = findLocalCharacterOwned(characterId, schoolId, teacher.getUid());
        HistoricalContext context = requireLocalContext(UUID.fromString(contextId), schoolId);

        if (character.getHistoricalContexts().remove(context)) {
            localCharacterRepo.save(character);
            draftStoriesHiding(character, List.of(context));
            log.info("Teacher {} unlinked local character {} from context {}", teacher.getUid(), characterId, contextId);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<LocalContentResponse> getCharacterContexts(String characterId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        Character character = requireLocalCharacter(UUID.fromString(characterId), schoolId);
        if (character.getHistoricalContexts() == null) {
            return List.of();
        }
        List<HistoricalContext> activeContexts = character.getHistoricalContexts().stream()
                .filter(ctx -> ctx.getDeletedAt() == null)
                .toList();
        if (activeContexts.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = activeContexts.stream().map(HistoricalContext::getContextId).toList();
        java.util.Map<UUID, List<String>> classIdsByEntityId = classLocalContentRepo
                .findByEntityIdInAndEntityType(ids, EntityType.CONTEXT)
                .stream()
                .collect(Collectors.groupingBy(
                        ClassLocalContent::getEntityId,
                        Collectors.mapping(c -> c.getClassId().toString(), Collectors.toList())));
        return activeContexts.stream()
                .map(ctx -> mapContextToResponse(ctx, classIdsByEntityId.getOrDefault(ctx.getContextId(), List.of())))
                .toList();
    }

    // ── School Trash & Restore ───────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<LocalContentResponse> getTrashedContexts(int page, int size, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        Pageable pageable = PageRequest.of(Math.max(page - 1, 0), size);
        Page<HistoricalContext> p = localContextRepo.findTrashBySchoolAndCreator(schoolId, resolveUserId(principal), pageable);
        return buildPage(mapContextPage(p));
    }

    @Override
    @Transactional
    public LocalContentResponse restoreLocalContext(String contextId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        HistoricalContext ctx = localContextRepo.findTrashedByIdAndSchool(UUID.fromString(contextId), schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bối cảnh trong thùng rác"));
        assertCreatedBy(ctx.getCreatedBy(), resolveUserId(principal));
        ensureContextNameFree(ctx.getContextId(), ctx.getName(), ctx.getContentScope(), contextClassIds(ctx.getContextId()),
                false, ctx.getCreatedBy(), schoolId);
        // Read before clearing it: the cascade restore matches children on this exact value
        LocalDateTime deletedAt = ctx.getDeletedAt();
        ctx.setDeletedAt(null);
        ctx.setContentStatus(Boolean.TRUE.equals(ctx.getIsPublished()) ? ContentStatus.ACTIVE : ContentStatus.DRAFT);
        ctx = localContextRepo.save(ctx);
        if (deletedAt != null && documentRepository != null) {
            documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(
                            ctx.getContextId(), EntityType.CONTEXT, true)
                    .stream()
                    .filter(doc -> deletedAt.equals(doc.getDeletedAt()))
                    .forEach(doc -> doc.setDeletedAt(null));
        }
        contextCascadeRestorer.restoreChildren(ctx.getContextId(), deletedAt);
        log.info("Restored local context {} for school {}", contextId, schoolId);
        return mapContextToResponse(ctx);
    }

    @Override
    @Transactional
    public void permanentDeleteLocalContext(String contextId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        HistoricalContext ctx = localContextRepo.findTrashedByIdAndSchool(UUID.fromString(contextId), schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy bối cảnh trong thùng rác"));
        assertCreatedBy(ctx.getCreatedBy(), resolveUserId(principal));
        cleanUpLocalContentLinks(ctx.getContextId(), EntityType.CONTEXT);
        localContextRepo.delete(ctx);
        log.info("Permanently deleted local context {} for school {}", contextId, schoolId);
    }

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<LocalContentResponse> getTrashedCharacters(int page, int size, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        Pageable pageable = PageRequest.of(Math.max(page - 1, 0), size);
        Page<Character> p = localCharacterRepo.findTrashBySchoolAndCreator(schoolId, resolveUserId(principal), pageable);
        return buildPage(mapCharacterPage(p));
    }

    @Override
    @Transactional
    public LocalContentResponse restoreLocalCharacter(String characterId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        Character c = localCharacterRepo.findTrashedByIdAndSchool(UUID.fromString(characterId), schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân vật trong thùng rác"));
        assertCreatedBy(c.getCreatedBy(), resolveUserId(principal));
        LocalDateTime deletedAt = c.getDeletedAt();
        c.setDeletedAt(null);
        c.setContentStatus(Boolean.TRUE.equals(c.getIsPublished()) ? ContentStatus.ACTIVE : ContentStatus.DRAFT);
        c = localCharacterRepo.save(c);
        if (deletedAt != null) {
            if (documentRepository != null) {
                documentRepository.findByEntityIdAndEntityTypeOrderByUploadDateDesc(
                                c.getCharacterId(), EntityType.CHARACTER, true)
                        .stream()
                        .filter(doc -> deletedAt.equals(doc.getDeletedAt()))
                        .forEach(doc -> doc.setDeletedAt(null));
            }
            if (chatSessionRepository != null) {
                chatSessionRepository.findByCharacter_CharacterIdAndDeletedAt(c.getCharacterId(), deletedAt)
                        .forEach(session -> {
                            session.setDeletedAt(null);
                            if (session.getMessages() != null) {
                                session.getMessages().stream()
                                        .filter(m -> deletedAt.equals(m.getDeletedAt()))
                                        .forEach(m -> m.setDeletedAt(null));
                            }
                        });
            }
            if (cascadeSoftDeleteHelper != null) {
                cascadeSoftDeleteHelper.restoreAssignmentsByTypeAndTarget(
                        com.historytalk.entity.enums.AssignmentType.AI_CHAT_ROLEPLAY,
                        c.getCharacterId(),
                        deletedAt);
            }
        }
        log.info("Restored local character {} for school {}", characterId, schoolId);
        return mapCharacterToResponse(c);
    }

    @Override
    @Transactional
    public void permanentDeleteLocalCharacter(String characterId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        Character c = localCharacterRepo.findTrashedByIdAndSchool(UUID.fromString(characterId), schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân vật trong thùng rác"));
        assertCreatedBy(c.getCreatedBy(), resolveUserId(principal));
        cleanUpLocalContentLinks(c.getCharacterId(), EntityType.CHARACTER);
        localCharacterRepo.delete(c);
        log.info("Permanently deleted local character {} for school {}", characterId, schoolId);
    }

    // ── Local Quizzes & Questions ─────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public PaginatedResponse<QuizStaffResponse> getLocalContextQuizzes(
            String contextId, int page, int size, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        requireLocalContext(UUID.fromString(contextId), schoolId);
        Pageable pageable = PageRequest.of(Math.max(page - 1, 0), size);
        Page<com.historytalk.entity.quiz.Quiz> p = quizRepository.findByContextIdAndDeletedAtIsNull(UUID.fromString(contextId), pageable);
        return buildPage(p.map(this::mapQuizToStaffResponse));
    }

    @Override
    @Transactional
    public QuizStaffResponse createLocalQuiz(
            String contextId, CreateQuizRequest request, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        User teacher = resolveUser(principal);
        requireLocalContext(UUID.fromString(contextId), schoolId);
        request.setContextId(contextId);
        return quizService.createQuiz(request, teacher.getUid());
    }

    @Override
    @Transactional(readOnly = true)
    public QuizStaffResponse getLocalQuizById(String quizId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        var quiz = quizRepository.findById(UUID.fromString(quizId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy quiz"));
        if (quiz.getDeletedAt() != null) {
            throw new ResourceNotFoundException("Không tìm thấy quiz");
        }
        if (quiz.getHistoricalContext() == null || quiz.getHistoricalContext().getSchool() == null
                || !quiz.getHistoricalContext().getSchool().getId().equals(schoolId)) {
            throw new UnauthorizedException("Bạn không có quyền truy cập quiz này");
        }
        return quizService.getQuizByIdForStaff(quizId);
    }

    @Override
    @Transactional
    public QuizStaffResponse updateLocalQuiz(String quizId, UpdateQuizRequest request, UserPrincipal principal) {
        requireOwnedLocalQuiz(quizId, principal);
        return quizService.updateQuiz(quizId, request);
    }

    @Override
    @Transactional
    public void deleteLocalQuiz(String quizId, UserPrincipal principal) {
        requireOwnedLocalQuiz(quizId, principal);
        quizService.softDeleteQuiz(quizId);
    }

    @Override
    @Transactional
    public QuizStaffResponse togglePublishLocalQuiz(String quizId, UserPrincipal principal) {
        var quiz = requireOwnedLocalQuiz(quizId, principal);
        boolean nextPublished = !Boolean.TRUE.equals(quiz.getIsPublished());
        if (!nextPublished) {
            ensureNotReferencedByAssignment(
                    com.historytalk.entity.enums.AssignmentType.QUIZ_TEST,
                    quiz.getQuizId(),
                    "Không thể ẩn bộ đề vì đang có bài tập giao cho học sinh sử dụng. Vui lòng hủy bài tập trước.");
        }
        quiz.setIsPublished(nextPublished);
        quizRepository.save(quiz);
        return quizService.getQuizByIdForStaff(quizId);
    }

    private com.historytalk.entity.quiz.Quiz requireOwnedLocalQuiz(String quizId, UserPrincipal principal) {
        UUID schoolId = resolveSchoolId(principal);
        UUID teacherId = resolveUserId(principal);
        var quiz = quizRepository.findById(UUID.fromString(quizId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy quiz"));
        if (quiz.getDeletedAt() != null) {
            throw new ResourceNotFoundException("Không tìm thấy quiz");
        }
        if (quiz.getHistoricalContext() == null || quiz.getHistoricalContext().getSchool() == null
                || !quiz.getHistoricalContext().getSchool().getId().equals(schoolId)) {
            throw new ForbiddenException(MSG11);
        }
        if (quiz.getCreatedBy() == null || !quiz.getCreatedBy().getUid().equals(teacherId)) {
            throw new ForbiddenException(MSG11);
        }
        return quiz;
    }

    private void ensureNotReferencedByAssignment(
            com.historytalk.entity.enums.AssignmentType type, UUID targetId, String message) {
        if (assignmentRepository != null && assignmentRepository.existsByAssignmentTypeAndTargetIdAndStatusNotAndDeletedAtIsNull(
                type, targetId, com.historytalk.entity.enums.AssignmentStatus.CANCELLED)) {
            throw new InvalidRequestException(message);
        }
    }

    /**
     * A story that is about to go back to draft (a speaker no longer fits its classes) must not be under an
     * assignment: its students would be left with a Visual Novel they can no longer open.
     */
    private void ensureStoryNotAssigned(HistoricalContext ctx) {
        ensureNotReferencedByAssignment(
                com.historytalk.entity.enums.AssignmentType.VISUAL_NOVEL_READING,
                ctx.getContextId(),
                "Không thể lưu thay đổi vì kịch bản Visual Novel của bối cảnh \"" + ctx.getName()
                        + "\" sẽ bị chuyển về nháp trong khi đang có bài tập giao cho học sinh. Vui lòng hủy bài tập trước.");
    }

    /**
     * Refuses a change that leaves a class with an assignment on a context (reading, map, story or one of its
     * quizzes) that the class's students can no longer open: hiding or unpublishing it, or narrowing its
     * class-only audience so the assigned class drops out. Checked against the context's state after the change.
     */
    private void ensureAssignedClassesKeepAccess(HistoricalContext ctx) {
        List<UUID> targets = new ArrayList<>();
        targets.add(ctx.getContextId());
        if (ctx.getQuizzes() != null) {
            ctx.getQuizzes().stream()
                    .filter(quiz -> quiz.getDeletedAt() == null)
                    .forEach(quiz -> targets.add(quiz.getQuizId()));
        }
        ensureAssignedClassesKeepAccess(
                List.of(com.historytalk.entity.enums.AssignmentType.CONTEXT_READING, com.historytalk.entity.enums.AssignmentType.BATTLE_MAP_MEMORY,
                        com.historytalk.entity.enums.AssignmentType.VISUAL_NOVEL_READING, com.historytalk.entity.enums.AssignmentType.QUIZ_TEST),
                targets,
                isVisibleToStudents(ctx.getIsPublished(), ctx.getContentStatus()) && ctx.getDeletedAt() == null,
                ctx.getContentScope(), ctx.getContextId(), EntityType.CONTEXT);
    }

    /** Same as for a context, for the chat-roleplay assignments on a character. */
    private void ensureAssignedClassesKeepAccess(Character character) {
        ensureAssignedClassesKeepAccess(
                List.of(com.historytalk.entity.enums.AssignmentType.AI_CHAT_ROLEPLAY),
                List.of(character.getCharacterId()),
                isVisibleToStudents(character.getIsPublished(), character.getContentStatus()) && character.getDeletedAt() == null,
                character.getContentScope(), character.getCharacterId(), EntityType.CHARACTER);
    }

    private void ensureAssignedClassesKeepAccess(
            List<com.historytalk.entity.enums.AssignmentType> types, List<UUID> targetIds, boolean visible,
            ContentScope scope, UUID entityId, EntityType entityType) {
        if (assignmentRepository == null) {
            return;
        }
        List<com.historytalk.entity.assignment.Assignment> assignments = assignmentRepository
                .findByAssignmentTypeInAndTargetIdInAndStatusNotAndDeletedAtIsNull(
                        types, targetIds, com.historytalk.entity.enums.AssignmentStatus.CANCELLED);
        if (assignments.isEmpty()) {
            return;
        }
        Set<UUID> sharedClasses = scope == ContentScope.CLASS_ONLY
                ? new HashSet<>(classLocalContentRepo.findClassIdsByEntityIdAndEntityType(entityId, entityType))
                : null;
        assignments.stream()
                .filter(a -> !visible || (sharedClasses != null && !sharedClasses.contains(a.getClassroom().getId())))
                .findFirst()
                .ifPresent(a -> {
                    throw new InvalidRequestException("Không thể lưu thay đổi vì lớp " + a.getClassroom().getClassName()
                            + " đang có bài tập \"" + a.getTitle() + "\" dùng nội dung này, học sinh lớp đó sẽ không mở được bài. "
                            + (visible
                                    ? "Hãy giữ lớp này trong danh sách lớp được xem hoặc hủy bài tập trước."
                                    : "Vui lòng hủy bài tập trước."));
                });
    }

    @Override
    @Transactional
    public QuestionResponse addLocalQuizQuestion(String quizId, QuestionRequest request, UserPrincipal principal) {
        requireOwnedLocalQuiz(quizId, principal);
        return quizService.addQuestion(quizId, request);
    }

    @Override
    @Transactional
    public void updateLocalQuizQuestion(String quizId, String questionId, QuestionRequest request, UserPrincipal principal) {
        requireOwnedLocalQuiz(quizId, principal);
        quizService.updateQuestion(quizId, questionId, request);
    }

    @Override
    @Transactional
    public void deleteLocalQuizQuestion(String quizId, String questionId, UserPrincipal principal) {
        requireOwnedLocalQuiz(quizId, principal);
        quizService.deleteQuestion(quizId, questionId);
    }

    private QuizStaffResponse mapQuizToStaffResponse(com.historytalk.entity.quiz.Quiz quiz) {
        return quizService.getQuizByIdForStaff(quiz.getQuizId().toString());
    }

    // ────────────────────────────────────────────────────────────────────────
    // battleMap JSON helpers
    // ────────────────────────────────────────────────────────────────────────

    private static final java.util.Set<String> VALID_BATTLE_MAP_MODES = java.util.Set.of("custom", "image");

    private static final java.util.Set<String> VALID_SYMBOL_TYPES = java.util.Set.of(
            "arrow", "flank", "march", "retreat",
            "infantry", "cavalry", "archer", "artillery", "armor",
            "navy", "airforce", "headquarters", "fort", "camp",
            "defenseLine", "stakes", "ambush", "clash", "victory",
            "destroyed", "step", "label"
    );

    private String serializeBattleMap(Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            String json = raw instanceof String s ? s : objectMapper.writeValueAsString(raw);
            java.util.Map<String, Object> map =
                    objectMapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String, Object>>() {});

            Object version = map.get("version");
            if (!Integer.valueOf(1).equals(version) && !"1".equals(String.valueOf(version))) {
                throw new InvalidRequestException("battleMap.version phải là 1");
            }

            Object mode = map.get("mode");
            if (mode == null || !VALID_BATTLE_MAP_MODES.contains(mode.toString())) {
                throw new InvalidRequestException(
                        "battleMap.mode phải là 'custom' hoặc 'image'. Nhận: " + mode);
            }

            Object imageUrl = map.get("imageUrl");
            if (imageUrl == null || imageUrl.toString().isBlank()) {
                throw new InvalidRequestException("battleMap.imageUrl không được để trống");
            }

            Object imageSource = map.get("imageSource");
            if (imageSource != null && imageSource.toString().length() > 500) {
                throw new InvalidRequestException("battleMap.imageSource tối đa 500 ký tự");
            }

            Object symbolsRaw = map.get("symbols");
            if (symbolsRaw instanceof java.util.List<?> symbols) {
                for (Object sym : symbols) {
                    if (sym instanceof java.util.Map<?, ?> symMap) {
                        Object symType = symMap.get("type");
                        if (symType != null && !VALID_SYMBOL_TYPES.contains(symType.toString())) {
                            throw new InvalidRequestException(
                                    "battleMap.symbols[].type không hợp lệ: " + symType);
                        }
                    }
                }
            }

            return json;
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new InvalidRequestException("battleMap không phải JSON hợp lệ: " + ex.getMessage());
        }
    }

    private Object deserializeJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<Object>() {});
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            log.warn("Could not deserialize battleMap: {}", ex.getMessage());
            return json;
        }
    }
}
