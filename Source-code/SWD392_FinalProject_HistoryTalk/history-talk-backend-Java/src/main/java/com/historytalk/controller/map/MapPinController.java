package com.historytalk.controller.map;

import com.historytalk.dto.ApiResponse;
import com.historytalk.entity.enums.FeatureCode;
import com.historytalk.security.RequiresFeature;
import com.historytalk.dto.map.CreateMapPinRequest;
import com.historytalk.dto.map.MapPinResponse;
import com.historytalk.dto.map.UpdateMapPinRequest;
import com.historytalk.service.map.MapPinService;
import com.historytalk.utils.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Interactive Map endpoints.
 *
 * All three operations are role-aware — admin and user share the same paths,
 * and the service layer applies different rules based on the caller's role.
 *
 * Base path: /api/v1/historical-contexts/{contextId}/map-pins
 */
@RestController
@RequestMapping("/api/v1/historical-contexts/{contextId}/map-pins")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Interactive Map", description = "Role-aware map pin endpoints for historical contexts")
public class MapPinController {

    private final MapPinService mapPinService;

    /**
     * GET /api/v1/historical-contexts/{contextId}/map-pins?year={year}
     *
     * Requires a signed-in user (the map is not public); customers also need the MAP feature.
     * - Signed-in user: ADMIN pins + caller's own USER pins.
     * - Admin role: ADMIN pins only (manages their own; user pins are private).
     */
    @RequiresFeature(FeatureCode.MAP)
    @GetMapping
    @Operation(
            summary = "Load map pins for a timeline year",
            description = """
                    Requires login; customers need the MAP feature of their tier.
                    Returns educational (ADMIN) pins plus the caller's own personal (USER) pins.
                    Filter by `year` uses exact match against the pin's pin_year.
                    """)
    public ResponseEntity<ApiResponse<List<MapPinResponse>>> getPins(
            @PathVariable String contextId,
            @RequestParam Integer year) {

        log.info("GET map-pins contextId={} year={}", contextId, year);

        // getUserId() returns null if unauthenticated — service uses this to decide fetch strategy
        String callerId = SecurityUtils.getUserId();
        String role     = SecurityUtils.getRoleName();

        List<MapPinResponse> data = mapPinService.getPins(contextId, year, callerId, role);

        return ResponseEntity.ok(ApiResponse.success(data, "Lấy danh sách map pin thành công"));
    }

    /**
     * POST /api/v1/historical-contexts/{contextId}/map-pins
     *
     * Creates a pin. Role determines type:
     * - Pin manager: creates an educational ADMIN pin.
     * - Learner: creates a personal USER pin on a live context.
     */
    @RequiresFeature(FeatureCode.MAP)
    @PostMapping
    @SecurityRequirement(name = "bearerAuth")
    @Operation(
            summary = "Create a map pin",
            description = """
                    Pin managers create educational ADMIN pins.
                    Authenticated learners create personal USER study pins.
                    """)
    public ResponseEntity<ApiResponse<MapPinResponse>> createPin(
            @PathVariable String contextId,
            @Valid @RequestBody CreateMapPinRequest request) {

        log.info("POST map-pin contextId={}", contextId);

        String callerId = SecurityUtils.getUserId();
        String role     = SecurityUtils.getRoleName();

        MapPinResponse data = mapPinService.createPin(contextId, request, callerId, role);

        return ResponseEntity.status(HttpStatus.CREATED)
                             .body(ApiResponse.success(data, "Tạo map pin thành công"));
    }

    /**
     * PUT /api/v1/historical-contexts/{contextId}/map-pins/{pinId}
     *
     * Partially updates a pin. Only the fields present in the request body are changed;
     * omitted fields keep their current value. Ownership enforced in service layer:
     * - Admin: can update any ADMIN pin on this context.
     * - User: can only update their own USER pin.
     * Returns 404 on any mismatch (no info leakage).
     */
    @RequiresFeature(FeatureCode.MAP)
    @PutMapping("/{pinId}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(
            summary = "Partially update a map pin",
            description = """
                    Partial update — only fields included in the body are changed.
                    Omitting a field keeps the current value.
                    Sending description="" clears the description (stores null).
                    Admins can update any ADMIN pin on this context.
                    Users can only update their own USER pins.
                    Returns 404 if the pin is not found or the caller is not the owner.
                    """)
    public ResponseEntity<ApiResponse<MapPinResponse>> updatePin(
            @PathVariable String contextId,
            @PathVariable String pinId,
            @Valid @RequestBody UpdateMapPinRequest request) {

        log.info("PUT map-pin pinId={} contextId={}", pinId, contextId);

        String callerId = SecurityUtils.getUserId();
        String role     = SecurityUtils.getRoleName();

        MapPinResponse data = mapPinService.updatePin(contextId, pinId, request, callerId, role);

        return ResponseEntity.ok(ApiResponse.success(data, "Cập nhật map pin thành công"));
    }

    /**
     * DELETE /api/v1/historical-contexts/{contextId}/map-pins/{pinId}
     *
     * Hard-deletes a pin. Ownership enforced in service layer:
     * - Admin: can delete any ADMIN pin on this context.
     * - User: can only delete their own USER pin.
     * Returns 404 on any mismatch (no info leakage).
     */
    @RequiresFeature(FeatureCode.MAP)
    @DeleteMapping("/{pinId}")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(
            summary = "Delete a map pin",
            description = """
                    Admins can delete any ADMIN pin on this context.
                    Teachers can only delete the pins they placed on their school's contexts (403 for a colleague's pin).
                    Users can only delete their own USER pins.
                    Returns 404 if the pin is not found or the caller is not the owner.
                    """)
    public ResponseEntity<Void> deletePin(
            @PathVariable String contextId,
            @PathVariable String pinId) {

        log.info("DELETE map-pin pinId={} contextId={}", pinId, contextId);

        String callerId = SecurityUtils.getUserId();
        String role     = SecurityUtils.getRoleName();

        mapPinService.deletePin(contextId, pinId, callerId, role);

        return ResponseEntity.noContent().build();
    }
}
