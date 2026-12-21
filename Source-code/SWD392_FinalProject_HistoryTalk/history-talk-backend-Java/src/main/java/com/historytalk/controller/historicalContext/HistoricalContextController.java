package com.historytalk.controller.historicalContext;

import com.historytalk.dto.ApiResponse;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.historicalContext.CreateHistoricalContextRequest;
import com.historytalk.dto.historicalContext.HistoricalContextResponse;
import com.historytalk.dto.historicalContext.UpdateHistoricalContextRequest;
import com.historytalk.entity.enums.EventCategory;
import com.historytalk.entity.enums.EventEra;
import com.historytalk.entity.enums.QuestType;
import com.historytalk.service.gamification.GamificationService;
import com.historytalk.service.historicalContext.HistoricalContextService;
import com.historytalk.utils.SecurityUtils;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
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

@RestController
@RequestMapping("/api/v1/historical-contexts")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Historical Context", description = "API endpoints for managing historical contexts")
public class HistoricalContextController {
    
    private final HistoricalContextService contextService;
    private final com.historytalk.service.historicalContext.HistoricalContextDocumentService contextDocumentService;
    private final GamificationService gamificationService;
    
    /**
     * GET /v1/historical-contexts
     * Retrieve all historical contexts
     */
    @GetMapping
    @Operation(summary = "Get all historical contexts", description = "Retrieve paginated historical contexts with optional filters")
    public ResponseEntity<ApiResponse<PaginatedResponse<HistoricalContextResponse>>> getAllContexts(
            @RequestParam(required = false, defaultValue = "") String search,
            @RequestParam(required = false) EventEra era,
            @RequestParam(required = false) EventCategory category,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "6") int limit) {
        
        log.info("GET /v1/historical-contexts - search: {}, era: {}, category: {}, page: {}, limit: {}",
                search, era, category, page, limit);
        
        var pageable = PageRequest.of(Math.max(page - 1, 0), limit, Sort.by(Sort.Direction.DESC, "createdAt"));
        String role = SecurityUtils.getRoleName();
        var response = contextService.getAllContexts(search, era, category, pageable, role);
        
        return ResponseEntity.ok(ApiResponse.success(
                response,
                "Lấy danh sách bối cảnh lịch sử thành công"
        ));
    }
    
    /**
     * GET /v1/historical-contexts/{contextId}
     * Retrieve a specific historical context by ID
     */
    @GetMapping("/{contextId}")
    @Operation(summary = "Get historical context by ID", description = "Retrieve details of a specific historical context")
    public ResponseEntity<ApiResponse<?>> getContextById(
            @PathVariable String contextId) {
        
        log.info("GET /v1/historical-contexts/{} ", contextId);
        
        String role = SecurityUtils.getRoleName();
        var response = contextService.getContextById(contextId, role);
        String userId = SecurityUtils.getUserId();
        if (userId != null) {
            gamificationService.recordProgress(userId, QuestType.READ_CONTEXT);
        }
        
        return ResponseEntity.ok(ApiResponse.success(
                response,
                "Lấy thông tin bối cảnh lịch sử thành công"
        ));
    }
    
    /**
     * POST /v1/historical-contexts
     * Create a new historical context (Staff only)
     */
    @PostMapping
    @PreAuthorize("hasRole('CONTENT_ADMIN')")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Create a new historical context", description = "Create a new global historical context (Content Admin only)")
    public ResponseEntity<ApiResponse<?>> createContext(
            @Valid @RequestBody CreateHistoricalContextRequest request) {
        
        log.info("POST /v1/historical-contexts - Creating context: {}", request.getName());
        String staffId = SecurityUtils.getUserId();
        var response = contextService.createContext(request, staffId);
        
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                response,
                "Tạo bối cảnh lịch sử thành công"
        ));
    }
    
    /**
     * PUT /v1/historical-contexts/{contextId}
     * Update an existing historical context
     */
    @PutMapping("/{contextId}")
    @PreAuthorize("hasRole('CONTENT_ADMIN')")
    @SecurityRequirement(name = "bearerAuth")
        @Operation(summary = "Update a historical context", description = "Update an existing global historical context (Content Admin only)")
    public ResponseEntity<ApiResponse<?>> updateContext(
            @PathVariable String contextId,
            @Valid @RequestBody UpdateHistoricalContextRequest request) {
        
        log.info("PUT /v1/historical-contexts/{} - Updating context", contextId);
        String staffId = SecurityUtils.getUserId();
        String staffRole = SecurityUtils.getRoleName();
        var response = contextService.updateContext(contextId, request, staffId, staffRole);
        
        return ResponseEntity.ok(ApiResponse.success(
                response,
                "Cập nhật bối cảnh lịch sử thành công"
        ));
    }
    
    /**
     * DELETE /v1/historical-contexts/{contextId}/battle-map
     * Remove the battle map only; the context and its pins stay
     */
    @DeleteMapping("/{contextId}/battle-map")
    @PreAuthorize("hasRole('CONTENT_ADMIN')")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Delete the battle map of a historical context",
               description = "Removes the battle map (image, sides, symbols, phases); the context, its characters and map pins stay. " +
                       "Refused while a map-memory assignment that is not cancelled uses it (Content Admin only).")
    public ResponseEntity<ApiResponse<?>> deleteBattleMap(@PathVariable String contextId) {
        log.info("DELETE /v1/historical-contexts/{}/battle-map", contextId);
        var response = contextService.deleteBattleMap(contextId, SecurityUtils.getRoleName());
        return ResponseEntity.ok(ApiResponse.success(response, "Đã xóa lược đồ trận đánh"));
    }

        /**
         * DELETE /v1/historical-contexts/{contextId}
         * Delete a historical context
         */
    @DeleteMapping("/{contextId}")
    @PreAuthorize("hasRole('CONTENT_ADMIN')")
    @SecurityRequirement(name = "bearerAuth")
        @Operation(summary = "Delete a historical context", description = "Delete a historical context (Staff/Admin only)")
    public ResponseEntity<Void> deleteContext(
            @PathVariable String contextId) {
        
        log.info("DELETE /v1/historical-contexts/{} - Deleting context", contextId);
        String staffId = SecurityUtils.getUserId();
        String staffRole = SecurityUtils.getRoleName();
        contextService.deleteContext(contextId, staffId, staffRole);
        
        return ResponseEntity.noContent().build();
    }

    /**
     * PATCH /v1/historical-contexts/{contextId}/soft-delete
     * Soft-delete a historical context (marks as deleted, preserves data)
     */
    @PatchMapping("/{contextId}/soft-delete")
    @PreAuthorize("hasRole('CONTENT_ADMIN')")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Soft-delete a historical context",
               description = "Mark a historical context as deleted (data preserved). Cascades to context documents, chat sessions, and quizzes; mapped characters remain independent.")
    public ResponseEntity<ApiResponse<?>> softDeleteContext(
            @PathVariable String contextId) {

        log.info("PATCH /v1/historical-contexts/{}/soft-delete", contextId);
        String userId = SecurityUtils.getUserId();
        String userRole = SecurityUtils.getRoleName();
        contextService.softDeleteContext(contextId, userId, userRole);

        return ResponseEntity.ok(ApiResponse.success(null, "Đã chuyển bối cảnh lịch sử vào thùng rác"));
    }

    /**
     * GET /v1/historical-contexts/{contextId}/documents
     * Alias shortcut route matching Express BE
     */
    @GetMapping("/{contextId}/documents")
    @Operation(summary = "Get documents by context ID (shortcut)", description = "Retrieve all documents belonging to a historical context")
    public ResponseEntity<ApiResponse<?>> getContextDocumentsAlias(@PathVariable String contextId) {
        log.info("GET /v1/historical-contexts/{}/documents", contextId);
        String role = SecurityUtils.getRoleName();
        var documents = contextDocumentService.getDocumentsByContextId(contextId, role);
        return ResponseEntity.ok(ApiResponse.success(documents, "Lấy danh sách tài liệu của bối cảnh thành công"));
    }

}
