package com.historytalk.service.map;

import com.historytalk.entity.enums.ContentScope;
import com.historytalk.security.ContentAccessPolicy;
import com.historytalk.dto.map.CreateMapPinRequest;
import com.historytalk.dto.map.MapPinResponse;
import com.historytalk.dto.map.UpdateMapPinRequest;
import com.historytalk.entity.historicalContext.HistoricalContext;
import com.historytalk.entity.map.MapPin;
import com.historytalk.entity.user.User;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.HistoricalContextRepository;
import com.historytalk.repository.MapPinRepository;
import com.historytalk.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.historytalk.exception.ForbiddenException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class MapPinServiceImpl implements MapPinService {

    private static final String PIN_OWNER_ADMIN = "ADMIN";
    private static final String PIN_OWNER_USER  = "USER";

    private final MapPinRepository    mapPinRepository;
    private final HistoricalContextRepository contextRepository;
    private final UserRepository      userRepository;
    private final ContentAccessPolicy contentAccessPolicy;

    // ─────────────────────────────────────────────────────────────────────────
    // GET – role-aware pin loading
    // ─────────────────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<MapPinResponse> getPins(String contextId, Integer year, String callerId, String role) {
        log.info("getPins contextId={} year={} callerId={} role={}", contextId, year, callerId, role);

        UUID ctxUuid = parseUuid(contextId, "context");

        // Verify context exists and is accessible
        HistoricalContext context = contextRepository.findById(ctxUuid)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy bối cảnh lịch sử với ID: " + contextId));

        boolean isEduManager = isEducationalManager(role, callerId, context);

        // Callers other than admins and school managers only see pins of published, live contexts
        if (!isEduManager && !isAdminRole(role)) {
            assertContextOpenToLearners(context, contextId, role);
        }

        // School-owned isolation check: outsiders cannot load pins of school-owned context
        assertSchoolContextAccess(context, contextId, callerId, role);

        List<MapPin> pins;
        if (callerId != null && !isAdminRole(role) && !isEduManager) {
            // Authenticated regular user: admin pins + own user pins
            pins = mapPinRepository.findVisiblePinsForUser(ctxUuid, year, UUID.fromString(callerId));
        } else {
            // Guest (callerId=null), admin, or educational manager: ADMIN pins only
            pins = mapPinRepository.findAdminPinsByContextAndYear(ctxUuid, year);
        }

        return pins.stream().map(this::mapToResponse).toList();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // POST – role-aware pin creation
    // ─────────────────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public MapPinResponse createPin(String contextId, CreateMapPinRequest request,
                                    String callerId, String role) {
        log.info("createPin contextId={} role={}", contextId, role);

        UUID ctxUuid = parseUuid(contextId, "context");

        HistoricalContext context = contextRepository.findById(ctxUuid)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy bối cảnh lịch sử với ID: " + contextId));

        if (context.getDeletedAt() != null) {
            throw new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId);
        }

        // School-owned isolation: students/teachers of other schools or external customers cannot pin on a school's local context
        assertSchoolContextAccess(context, contextId, callerId, role);

        User creator = userRepository.findById(UUID.fromString(callerId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng: " + callerId));

        String pinOwnerType;

        if (canManageOfficialPins(role, callerId, context)) {
            // Admin, or the teacher who wrote the school context, creates an educational ADMIN pin.
            assertTeacherOwnsContext(context, callerId, role, "Bạn chỉ có thể ghim vị trí cho sự kiện do mình tạo");
            pinOwnerType = PIN_OWNER_ADMIN;
        } else if (isRegularUserRole(role)) {
            // Regular user creates a personal USER study pin.
            assertContextOpenToLearners(context, contextId, role);
            pinOwnerType = PIN_OWNER_USER;
        } else {
            // Other non-learning roles may not place pins
            throw new ForbiddenException("Bạn không có quyền tạo ghim bản đồ");
        }

        MapPin pin = MapPin.builder()
                .historicalContext(context)
                .createdBy(creator)
                .pinOwnerType(pinOwnerType)
                .label(request.getLabel().trim())
                .description(request.getDescription())
                .latitude(request.getLatitude())
                .longitude(request.getLongitude())
                .pinYear(request.getPinYear())
                .build();

        MapPin saved = mapPinRepository.save(pin);
        log.info("Map pin created: pinId={} pinOwnerType={}", saved.getPinId(), saved.getPinOwnerType());
        return mapToResponse(saved);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // DELETE – role-aware hard delete
    // ─────────────────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public void deletePin(String contextId, String pinId, String callerId, String role) {
        log.info("deletePin pinId={} contextId={} role={}", pinId, contextId, role);

        UUID pinUuid = parseUuid(pinId, "pin");
        UUID ctxUuid = parseUuid(contextId, "context");

        MapPin pin = mapPinRepository.findByPinIdAndDeletedAtIsNull(pinUuid)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy map pin với ID: " + pinId));

        // Verify pin belongs to the given context
        if (!pin.getHistoricalContext().getContextId().equals(ctxUuid)) {
            throw new ResourceNotFoundException("Không tìm thấy map pin với ID: " + pinId);
        }

        assertSchoolContextAccess(pin.getHistoricalContext(), contextId, callerId, role);

        if (canManageOfficialPins(role, callerId, pin.getHistoricalContext())) {
            // Admins or educational managers can only delete ADMIN pins, not user's personal pins
            if (!PIN_OWNER_ADMIN.equals(pin.getPinOwnerType())) {
                throw new ResourceNotFoundException("Không tìm thấy map pin với ID: " + pinId);
            }
            // Teachers of a school share its contexts, but not the right to delete each other's pins
            if ("TEACHER".equalsIgnoreCase(role)
                    && !pin.getCreatedBy().getUid().toString().equals(callerId)) {
                throw new ForbiddenException("Bạn chỉ có thể xóa ghim do mình tạo");
            }
        } else {
            assertContextOpenToLearners(pin.getHistoricalContext(), contextId, role);
            // Regular users can only delete their own USER pins
            if (!PIN_OWNER_USER.equals(pin.getPinOwnerType())
                    || !pin.getCreatedBy().getUid().toString().equals(callerId)) {
                throw new ResourceNotFoundException("Không tìm thấy map pin với ID: " + pinId);
            }
        }

        mapPinRepository.delete(pin);
        log.info("Map pin hard-deleted: pinId={}", pinId);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // PUT – role-aware partial update
    // ─────────────────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public MapPinResponse updatePin(String contextId, String pinId, UpdateMapPinRequest request,
                                    String callerId, String role) {
        log.info("updatePin pinId={} contextId={} role={}", pinId, contextId, role);

        UUID pinUuid = parseUuid(pinId, "pin");
        UUID ctxUuid = parseUuid(contextId, "context");

        MapPin pin = mapPinRepository.findByPinIdAndDeletedAtIsNull(pinUuid)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy map pin với ID: " + pinId));

        // Verify pin belongs to the given context
        if (!pin.getHistoricalContext().getContextId().equals(ctxUuid)) {
            throw new ResourceNotFoundException("Không tìm thấy map pin với ID: " + pinId);
        }

        assertSchoolContextAccess(pin.getHistoricalContext(), contextId, callerId, role);

        // Ownership check — same 404-on-mismatch pattern as deletePin
        if (canManageOfficialPins(role, callerId, pin.getHistoricalContext())) {
            // Admins or educational managers can only update ADMIN pins
            if (!PIN_OWNER_ADMIN.equals(pin.getPinOwnerType())) {
                throw new ResourceNotFoundException("Không tìm thấy map pin với ID: " + pinId);
            }
            assertTeacherOwnsContext(pin.getHistoricalContext(), callerId, role,
                    "Bạn chỉ có thể sửa ghim của sự kiện do mình tạo");
        } else {
            assertContextOpenToLearners(pin.getHistoricalContext(), contextId, role);
            // Regular users can only update their own USER pins
            if (!PIN_OWNER_USER.equals(pin.getPinOwnerType())
                    || !pin.getCreatedBy().getUid().toString().equals(callerId)) {
                throw new ResourceNotFoundException("Không tìm thấy map pin với ID: " + pinId);
            }
        }

        // Partial update — only apply fields that were explicitly sent (non-null)
        if (request.getDescription() != null) {
            // Empty string "" is the signal to clear the description
            pin.setDescription(request.getDescription().isEmpty() ? null : request.getDescription());
        }

        if (request.getLabel() != null) {
            String trimmedLabel = request.getLabel().trim();
            if (trimmedLabel.isEmpty()) {
                throw new InvalidRequestException("label không được rỗng khi được cung cấp");
            }
            pin.setLabel(trimmedLabel);
        }

        if (request.getLatitude() != null) {
            pin.setLatitude(request.getLatitude());
        }

        if (request.getLongitude() != null) {
            pin.setLongitude(request.getLongitude());
        }

        if (request.getPinYear() != null) {
            pin.setPinYear(request.getPinYear());
        }

        MapPin saved = mapPinRepository.save(pin);
        log.info("Map pin updated: pinId={}", saved.getPinId());
        return mapToResponse(saved);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // CASCADE – called by HistoricalContextServiceImpl.softDeleteContext() / ContextCascadeRestorer
    // ─────────────────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public void softDeleteAllPinsForContext(String contextId, LocalDateTime deletedAt) {
        UUID ctxUuid = parseUuid(contextId, "context");
        List<MapPin> pins = mapPinRepository.findByHistoricalContext_ContextIdAndDeletedAtIsNull(ctxUuid);
        if (pins.isEmpty()) return;

        pins.forEach(p -> p.setDeletedAt(deletedAt));
        mapPinRepository.saveAll(pins);
        log.info("Cascade soft-deleted {} map pins for contextId={}", pins.size(), contextId);
    }

    @Override
    @Transactional
    public void restorePinsForContext(String contextId, LocalDateTime deletedAt) {
        UUID ctxUuid = parseUuid(contextId, "context");
        List<MapPin> pins = mapPinRepository.findByHistoricalContext_ContextIdAndDeletedAt(ctxUuid, deletedAt);
        if (pins.isEmpty()) return;

        pins.forEach(p -> p.setDeletedAt(null));
        mapPinRepository.saveAll(pins);
        log.info("Cascade restored {} map pins for contextId={}", pins.size(), contextId);
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private MapPinResponse mapToResponse(MapPin pin) {
        return MapPinResponse.builder()
                .pinId(pin.getPinId().toString())
                .contextId(pin.getHistoricalContext().getContextId().toString())
                .createdBy(pin.getCreatedBy().getUid().toString())
                .pinOwnerType(pin.getPinOwnerType())
                .label(pin.getLabel())
                .description(pin.getDescription())
                .latitude(pin.getLatitude())
                .longitude(pin.getLongitude())
                .pinYear(pin.getPinYear())
                .createdAt(pin.getCreatedAt())
                .updatedAt(pin.getUpdatedAt())
                .build();
    }

    private boolean isAdminRole(String role) {
        return role != null && (
                "CONTENT_ADMIN".equalsIgnoreCase(role)
                || "STAFF".equalsIgnoreCase(role)
                || "ADMIN".equalsIgnoreCase(role)
        );
    }

    private void assertSchoolContextAccess(HistoricalContext context, String contextId, String callerId, String role) {
        if (context == null || context.getSchool() == null || isAdminRole(role)) {
            return;
        }
        User caller = null;
        if (callerId != null) {
            try {
                caller = userRepository.findById(UUID.fromString(callerId)).orElse(null);
            } catch (Exception ignored) {
            }
        }
        UUID userSchoolId = caller != null && caller.getSchool() != null ? caller.getSchool().getId() : null;
        if (userSchoolId == null || !userSchoolId.equals(context.getSchool().getId())) {
            throw new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId);
        }
        // A class-only context belongs to its classes: students of the school's other classes must not read its
        // pins (titles, narration) or pin on it either. Same rule as the context itself (ContentAccessPolicy).
        // Teachers and School Admins manage pins and keep their access.
        if (context.getContentScope() == ContentScope.CLASS_ONLY
                && !"TEACHER".equalsIgnoreCase(role)
                && !"SCHOOL_ADMIN".equalsIgnoreCase(role)
                && !contentAccessPolicy.canView(context, caller, role)) {
            throw new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId);
        }
    }

    /**
     * Callers that are not pin managers only work with pins of a live context (BUS-SPEC §3 "View Public Contexts").
     * A soft-deleted context is closed to all of them. An unpublished context is closed to everyone except
     * teachers, who keep their personal pins (rule decided 2026-11-30: CUSTOMER and SCHOOL_STUDENT are blocked;
     * guests and other roles keep the previous behaviour). A hidden context answers 404 so its existence is not leaked.
     */
    private void assertContextOpenToLearners(HistoricalContext context, String contextId, String role) {
        boolean hidden = context.getDeletedAt() != null
                || (!Boolean.TRUE.equals(context.getIsPublished()) && !isUnpublishedExemptRole(role));
        if (hidden) {
            throw new ResourceNotFoundException("Không tìm thấy bối cảnh lịch sử với ID: " + contextId);
        }
    }

    /** Teachers may keep working with their personal pins while a context is unpublished. */
    private boolean isUnpublishedExemptRole(String role) {
        return "TEACHER".equalsIgnoreCase(role);
    }

    /**
     * Official pins are part of the battle content, which only content admins and teachers create or change.
     * Teachers are limited to contexts of their own school.
     */
    private boolean canManageOfficialPins(String role, String callerId, HistoricalContext context) {
        return "CONTENT_ADMIN".equalsIgnoreCase(role)
                || ("TEACHER".equalsIgnoreCase(role) && isEducationalManager(role, callerId, context));
    }

    /** Teachers read their colleagues' school-wide contexts but only place and change pins on their own, like its battle map. */
    private void assertTeacherOwnsContext(HistoricalContext context, String callerId, String role, String message) {
        if ("TEACHER".equalsIgnoreCase(role)
                && (context.getCreatedBy() == null || !context.getCreatedBy().getUid().toString().equals(callerId))) {
            throw new ForbiddenException(message);
        }
    }

    private boolean isEducationalManager(String role, String callerId, HistoricalContext context) {
        if (context == null || context.getSchool() == null || callerId == null) {
            return false;
        }
        if (!"TEACHER".equalsIgnoreCase(role) && !"SCHOOL_ADMIN".equalsIgnoreCase(role)) {
            return false;
        }
        try {
            return userRepository.findById(UUID.fromString(callerId))
                    .map(u -> u.getSchool() != null && u.getSchool().getId().equals(context.getSchool().getId()))
                    .orElse(false);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Returns true for roles that learn from the system and are allowed
     * to place personal (USER) study pins.
     */
    private boolean isRegularUserRole(String role) {
        return role != null && (
                "CUSTOMER".equalsIgnoreCase(role)
                || "SCHOOL_STUDENT".equalsIgnoreCase(role)
                || "TEACHER".equalsIgnoreCase(role)
        );
    }

    private UUID parseUuid(String value, String label) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("ID " + label + " sai định dạng: " + value);
        }
    }
}
