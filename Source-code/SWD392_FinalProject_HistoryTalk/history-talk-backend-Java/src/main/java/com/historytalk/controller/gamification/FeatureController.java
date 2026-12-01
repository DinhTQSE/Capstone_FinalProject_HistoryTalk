package com.historytalk.controller.gamification;

import com.historytalk.dto.ApiResponse;
import com.historytalk.dto.gamification.FeatureResponse;
import com.historytalk.service.gamification.TierService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/system-admin/features")
@RequiredArgsConstructor
@Tag(name = "Tiers", description = "API endpoints for managing membership tiers")
public class FeatureController {

    private final TierService tierService;

    @GetMapping
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "List the feature catalog (System Admin only)")
    public ResponseEntity<ApiResponse<List<FeatureResponse>>> getFeatures() {
        return ResponseEntity.ok(ApiResponse.success(tierService.getFeatureCatalog(),
                "Lấy danh sách tính năng thành công"));
    }
}
