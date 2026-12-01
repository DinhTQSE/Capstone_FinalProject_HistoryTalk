package com.historytalk.controller.gamification;

import com.historytalk.dto.ApiResponse;
import com.historytalk.dto.gamification.CreateTierPlanRequest;
import com.historytalk.dto.gamification.TierPlanResponse;
import com.historytalk.service.gamification.TierPlanService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/system-admin/tier-plans")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Tier Plans", description = "API endpoints for managing purchasable tier plans")
@SecurityRequirement(name = "bearerAuth")
public class TierPlanController {

    private final TierPlanService tierPlanService;

    @GetMapping
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    @Operation(summary = "Get all tier plans (System Admin only)")
    public ResponseEntity<ApiResponse<List<TierPlanResponse>>> getAll() {
        log.info("GET /tier-plans");
        return ResponseEntity.ok(ApiResponse.success(tierPlanService.getAll(), "Lấy danh sách gói thời hạn thành công"));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    @Operation(summary = "Get tier plan by ID (System Admin only)")
    public ResponseEntity<ApiResponse<TierPlanResponse>> getById(@PathVariable String id) {
        log.info("GET /tier-plans/{}", id);
        return ResponseEntity.ok(ApiResponse.success(tierPlanService.getById(id), "Lấy thông tin gói thời hạn thành công"));
    }

    @PostMapping
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    @Operation(summary = "Create a tier plan (System Admin only)")
    public ResponseEntity<ApiResponse<TierPlanResponse>> create(@Valid @RequestBody CreateTierPlanRequest request) {
        log.info("POST /tier-plans - tierId: {}", request.getTierId());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(tierPlanService.create(request), "Tạo gói thời hạn thành công"));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    @Operation(summary = "Update a tier plan (System Admin only)")
    public ResponseEntity<ApiResponse<TierPlanResponse>> update(
            @PathVariable String id,
            @Valid @RequestBody CreateTierPlanRequest request) {
        log.info("PUT /tier-plans/{}", id);
        return ResponseEntity.ok(ApiResponse.success(tierPlanService.update(id, request), "Cập nhật gói thời hạn thành công"));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    @Operation(summary = "Delete a tier plan (System Admin only)")
    public ResponseEntity<ApiResponse<?>> delete(@PathVariable String id) {
        log.info("DELETE /tier-plans/{}", id);
        tierPlanService.delete(id);
        return ResponseEntity.ok(ApiResponse.success(null, "Xóa gói thời hạn thành công"));
    }
}
