package com.historytalk.security;

import com.historytalk.entity.character.Character;
import com.historytalk.entity.document.Document;
import com.historytalk.entity.enums.ContentScope;
import com.historytalk.entity.enums.EntityType;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import com.historytalk.repository.CharacterRepository;
import com.historytalk.repository.ClassLocalContentRepository;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.classroom.ClassStudentRepository;
import com.historytalk.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Who may read historical contexts, characters and their documents through the shared (non-teacher) endpoints.
 *
 * <ul>
 *   <li>Staff (Content Admin, System Admin) see everything, drafts and deleted rows included.</li>
 *   <li>Global content (no school) is visible to everyone once published and not deleted.</li>
 *   <li>School-owned (local) content is visible only to users of the same school, and only once published,
 *       except that the author and that school's School Admin always see unpublished drafts of their school.
 *       Teachers and School Admins are NOT staff here: they manage local content through /teacher/local-contents
 *       and /school-admin/local-contents.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class ContentAccessPolicy {

    private final UserRepository userRepository;
    private final HistoricalContextRepository contextRepository;
    private final CharacterRepository characterRepository;

    @Autowired(required = false)
    private ClassLocalContentRepository classLocalContentRepository;

    @Autowired(required = false)
    private ClassStudentRepository classStudentRepository;

    /** Content staff: the only roles allowed to see drafts of global content and to write through shared endpoints. */
    public static boolean isStaff(String role) {
        if (role == null) return false;
        String r = role.toUpperCase(Locale.ROOT).replace("ROLE_", "");
        return "CONTENT_ADMIN".equals(r) || "SYSTEM_ADMIN".equals(r) || "STAFF".equals(r) || "ADMIN".equals(r);
    }

    public boolean canView(HistoricalContext ctx, String role) {
        if (ctx == null) return false;
        if (isStaff(role)) return true;
        return canViewOwned(ctx.getSchool(), ctx.getContentScope(), ctx.getContextId(), EntityType.CONTEXT,
                ctx.getIsPublished(), ctx.getDeletedAt(), ctx.getCreatedBy(), currentUser());
    }

    public boolean canView(HistoricalContext ctx, User viewer, String role) {
        if (ctx == null) return false;
        if (isStaff(role)) return true;
        return canViewOwned(ctx.getSchool(), ctx.getContentScope(), ctx.getContextId(), EntityType.CONTEXT,
                ctx.getIsPublished(), ctx.getDeletedAt(), ctx.getCreatedBy(), Optional.ofNullable(viewer));
    }

    public boolean canView(Character character, String role) {
        if (character == null) return false;
        if (isStaff(role)) return true;
        return canViewOwned(character.getSchool(), character.getContentScope(), character.getCharacterId(), EntityType.CHARACTER,
                character.getIsPublished(), character.getDeletedAt(), character.getCreatedBy(), currentUser());
    }

    public boolean canView(Character character, User viewer, String role) {
        if (character == null) return false;
        if (isStaff(role)) return true;
        return canViewOwned(character.getSchool(), character.getContentScope(), character.getCharacterId(), EntityType.CHARACTER,
                character.getIsPublished(), character.getDeletedAt(), character.getCreatedBy(), Optional.ofNullable(viewer));
    }

    /**
     * Contexts the signed-in caller may see, for trimming a character's linked contexts: a school-wide character
     * can be linked to a class-only, draft or hidden context, whose name and description must not reach others.
     * Results are cached per context for the life of the predicate.
     */
    public Predicate<HistoricalContext> contextFilter(String role) {
        if (isStaff(role)) return ctx -> ctx != null;
        return cachedContextFilter(currentUser());
    }

    /** Same as {@link #contextFilter(String)} for a known user, e.g. the owner of a chat session. */
    public Predicate<HistoricalContext> contextFilter(User viewer) {
        if (viewer != null && viewer.getRole() != null && isStaff(viewer.getRole().name())) return ctx -> ctx != null;
        return cachedContextFilter(Optional.ofNullable(viewer));
    }

    private Predicate<HistoricalContext> cachedContextFilter(Optional<User> viewer) {
        Map<UUID, Boolean> visible = new HashMap<>();
        return ctx -> ctx != null && visible.computeIfAbsent(ctx.getContextId(), id -> canViewOwned(
                ctx.getSchool(), ctx.getContentScope(), id, EntityType.CONTEXT,
                ctx.getIsPublished(), ctx.getDeletedAt(), ctx.getCreatedBy(), viewer));
    }

    /** A document is visible when it is not deleted and its parent context / character is visible. */
    public boolean canView(Document doc, String role) {
        return documentFilter(role).test(doc);
    }

    /**
     * Predicate for filtering many documents in one request: the caller and each parent are loaded once.
     */
    public Predicate<Document> documentFilter(String role) {
        if (isStaff(role)) return doc -> doc != null;
        Optional<User> viewer = currentUser();
        Map<UUID, Boolean> parentVisible = new HashMap<>();
        return doc -> {
            if (doc == null || doc.getDeletedAt() != null || doc.getEntityId() == null) return false;
            return parentVisible.computeIfAbsent(doc.getEntityId(), id -> {
                if (doc.getEntityType() == EntityType.CONTEXT) {
                    return contextRepository.findById(id)
                            .map(c -> canViewOwned(c.getSchool(), c.getContentScope(), c.getContextId(), EntityType.CONTEXT,
                                    c.getIsPublished(), c.getDeletedAt(), c.getCreatedBy(), viewer))
                            .orElse(false);
                }
                if (doc.getEntityType() == EntityType.CHARACTER) {
                    return characterRepository.findById(id)
                            .map(c -> canViewOwned(c.getSchool(), c.getContentScope(), c.getCharacterId(), EntityType.CHARACTER,
                                    c.getIsPublished(), c.getDeletedAt(), c.getCreatedBy(), viewer))
                            .orElse(false);
                }
                return false;
            });
        };
    }

    private boolean canViewOwned(School school, ContentScope scope, UUID entityId, EntityType entityType,
                                 Boolean isPublished, LocalDateTime deletedAt, User createdBy,
                                 Optional<User> viewer) {
        if (deletedAt != null) return false;
        boolean published = Boolean.TRUE.equals(isPublished);
        if (school == null) return published;

        if (viewer.isEmpty()) return false;
        User user = viewer.get();
        if (user.getSchool() == null || !school.getId().equals(user.getSchool().getId())) return false;

        boolean isAuthor = createdBy != null && user.getUid().equals(createdBy.getUid());
        if (isAuthor || user.getRole() == UserRole.SCHOOL_ADMIN) return true;
        if (!published) return false;

        if (scope == ContentScope.CLASS_ONLY) {
            if (user.getRole() == UserRole.SCHOOL_ADMIN) {
                return true;
            }
            if (user.getRole() == UserRole.TEACHER) {
                return false;
            }
            if (classLocalContentRepository != null && classStudentRepository != null && entityId != null) {
                List<UUID> assignedClassIds = classLocalContentRepository
                        .findClassIdsByEntityIdAndEntityType(entityId, entityType);
                if (assignedClassIds.isEmpty()) {
                    return false;
                }
                return classStudentRepository.findActiveClassroomsByStudentUid(user.getUid()).stream()
                        .anyMatch(c -> assignedClassIds.contains(c.getId()));
            }
        }
        return true;
    }

    private Optional<User> currentUser() {
        String userId = SecurityUtils.getUserId();
        if (userId == null) return Optional.empty();
        try {
            return userRepository.findById(UUID.fromString(userId));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
