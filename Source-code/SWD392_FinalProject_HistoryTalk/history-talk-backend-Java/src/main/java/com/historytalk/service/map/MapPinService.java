package com.historytalk.service.map;

import com.historytalk.dto.map.CreateMapPinRequest;
import com.historytalk.dto.map.MapPinResponse;
import com.historytalk.dto.map.UpdateMapPinRequest;

import java.time.LocalDateTime;
import java.util.List;

public interface MapPinService {

    /**
     * Load map pins for a historical context at a specific year.
     * Behavior differs by caller:
     * - Guest (callerId = null): returns ADMIN pins only.
     * - Authenticated user: returns ADMIN pins + caller's own USER pins.
     * - Admin role: returns ADMIN pins only (manages own pins, user pins are private).
     */
    List<MapPinResponse> getPins(String contextId, Integer year, String callerId, String role);

    /**
     * Create a map pin. Role determines pin_owner_type:
     * - Pin manager (CONTENT_ADMIN, teacher of the owning school): creates an ADMIN pin.
     * - Learner role: creates a personal USER pin on a live context; an unpublished
     *                 context is closed to customers and school students.
     */
    MapPinResponse createPin(String contextId, CreateMapPinRequest request,
                             String callerId, String role);

    /**
     * Delete a map pin (hard delete).
     * - Admin role: can delete any ADMIN pin on this context.
     * - Teacher (school context): can only delete the ADMIN pins they created; ForbiddenException for a colleague's.
     * - User role: can only delete their own USER pin.
     * Throws ResourceNotFoundException on any mismatch (no info leakage).
     */
    void deletePin(String contextId, String pinId, String callerId, String role);

    /**
     * Partially update a map pin. Only non-null fields in the request are applied.
     * - Admin role: can update any ADMIN pin on this context.
     * - User role:  can only update their own USER pin.
     * Throws ResourceNotFoundException on any mismatch (no info leakage).
     */
    MapPinResponse updatePin(String contextId, String pinId, UpdateMapPinRequest request,
                             String callerId, String role);

    /**
     * Soft-delete all non-deleted pins for a context, stamping the context's own deletedAt.
     * Called from HistoricalContextServiceImpl.softDeleteContext() cascade.
     */
    void softDeleteAllPinsForContext(String contextId, LocalDateTime deletedAt);

    /**
     * Restore the pins the context soft-delete cascade removed: only pins whose deletedAt equals
     * the given value. Called from ContextCascadeRestorer when a context is restored.
     */
    void restorePinsForContext(String contextId, LocalDateTime deletedAt);
}
