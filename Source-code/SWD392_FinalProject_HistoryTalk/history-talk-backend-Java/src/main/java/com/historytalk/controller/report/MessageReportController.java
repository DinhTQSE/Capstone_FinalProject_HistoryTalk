package com.historytalk.controller.report;

import com.historytalk.dto.ApiResponse;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.report.CreateMessageReportRequest;
import com.historytalk.dto.report.MessageReportResponse;
import com.historytalk.dto.report.ReviewMessageReportRequest;
import com.historytalk.entity.enums.MessageReportStatus;
import com.historytalk.security.UserPrincipal;
import com.historytalk.service.report.MessageReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Message Reports", description = "Reports of wrong or inappropriate AI chat answers, handled by the school admin or the system admin")
public class MessageReportController {

    private final MessageReportService messageReportService;

    @PostMapping("/message-reports")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'SCHOOL_STUDENT', 'TEACHER')")
    @Operation(summary = "Report an AI answer: a school user's report goes to the school admin, anyone else's to the system admin")
    public ResponseEntity<ApiResponse<MessageReportResponse>> createReport(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateMessageReportRequest request) {
        log.info("POST /api/v1/message-reports (message={})", request.getMessageId());
        MessageReportResponse response = messageReportService.createReport(principal, request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(response, "Đã gửi báo lỗi. Cảm ơn bạn đã góp ý!"));
    }

    @GetMapping("/message-reports/mine")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'SCHOOL_STUDENT', 'TEACHER')")
    @Operation(summary = "The current user's reports and how they were handled")
    public ResponseEntity<ApiResponse<PaginatedResponse<MessageReportResponse>>> getMyReports(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "limit", defaultValue = "10") int limit) {
        return ResponseEntity.ok(ApiResponse.success(
                messageReportService.getMyReports(principal, pageOf(page, limit)), "Lấy danh sách báo lỗi thành công"));
    }

    @GetMapping("/school-admin/message-reports")
    @PreAuthorize("hasRole('SCHOOL_ADMIN')")
    @Operation(summary = "School Admin views the reports sent by the school's students and teachers")
    public ResponseEntity<ApiResponse<PaginatedResponse<MessageReportResponse>>> getSchoolReports(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(value = "status", required = false) MessageReportStatus status,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "limit", defaultValue = "10") int limit) {
        return ResponseEntity.ok(ApiResponse.success(
                messageReportService.getSchoolReports(principal, status, pageOf(page, limit)), "Lấy danh sách báo lỗi thành công"));
    }

    @PutMapping("/school-admin/message-reports/{reportId}/review")
    @PreAuthorize("hasRole('SCHOOL_ADMIN')")
    @Operation(summary = "School Admin resolves, rejects or escalates a report to the system admin")
    public ResponseEntity<ApiResponse<MessageReportResponse>> reviewAsSchoolAdmin(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable("reportId") UUID reportId,
            @Valid @RequestBody ReviewMessageReportRequest request) {
        log.info("PUT /api/v1/school-admin/message-reports/{}/review ({})", reportId, request.getAction());
        return ResponseEntity.ok(ApiResponse.success(
                messageReportService.reviewAsSchoolAdmin(principal, reportId, request), "Đã cập nhật báo lỗi"));
    }

    @GetMapping("/admin/message-reports")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    @Operation(summary = "System Admin views customers' reports and those escalated by school admins")
    public ResponseEntity<ApiResponse<PaginatedResponse<MessageReportResponse>>> getSystemReports(
            @RequestParam(value = "status", required = false) MessageReportStatus status,
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "limit", defaultValue = "10") int limit) {
        return ResponseEntity.ok(ApiResponse.success(
                messageReportService.getSystemReports(status, pageOf(page, limit)), "Lấy danh sách báo lỗi thành công"));
    }

    @PutMapping("/admin/message-reports/{reportId}/review")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    @Operation(summary = "System Admin resolves or rejects a report")
    public ResponseEntity<ApiResponse<MessageReportResponse>> reviewAsSystemAdmin(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable("reportId") UUID reportId,
            @Valid @RequestBody ReviewMessageReportRequest request) {
        log.info("PUT /api/v1/admin/message-reports/{}/review ({})", reportId, request.getAction());
        return ResponseEntity.ok(ApiResponse.success(
                messageReportService.reviewAsSystemAdmin(principal, reportId, request), "Đã cập nhật báo lỗi"));
    }

    private static Pageable pageOf(int page, int limit) {
        return PageRequest.of(Math.max(0, page - 1), Math.min(50, Math.max(1, limit)));
    }
}
