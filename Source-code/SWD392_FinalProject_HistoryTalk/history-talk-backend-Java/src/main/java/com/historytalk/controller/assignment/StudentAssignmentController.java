package com.historytalk.controller.assignment;

import com.historytalk.dto.ApiResponse;
import com.historytalk.dto.PaginatedApiResponse;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.assignment.AntiCheatSummaryResponse;
import com.historytalk.dto.assignment.BattleMapCompareRequest;
import com.historytalk.dto.assignment.BattleMapCompareResponse;
import com.historytalk.dto.assignment.LogAntiCheatEventRequest;
import com.historytalk.dto.assignment.ReadingHeartbeatRequest;
import com.historytalk.dto.assignment.ReadingHeartbeatResponse;
import com.historytalk.dto.assignment.StudentAssignmentResponse;
import com.historytalk.dto.assignment.StudentSubmissionResponse;
import com.historytalk.dto.assignment.SubmitAssignmentRequest;
import com.historytalk.entity.enums.SubmissionStatus;
import com.historytalk.security.UserPrincipal;
import com.historytalk.service.assignment.StudentAssignmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/student/assignments")
@RequiredArgsConstructor
@Tag(name = "Student Assignment Execution", description = "Endpoints for students to view, start and submit multi-task assignments (US-SP6-05)")
public class StudentAssignmentController {

    private final StudentAssignmentService studentAssignmentService;

    @GetMapping
    @PreAuthorize("hasRole('SCHOOL_STUDENT')")
    @Operation(summary = "Lấy danh sách bài tập được giao cho học sinh có phân trang và lọc theo trạng thái/lớp")
    public ResponseEntity<PaginatedApiResponse<StudentAssignmentResponse>> getMyAssignments(
            @RequestParam(required = false) UUID classroomId,
            @RequestParam(required = false) SubmissionStatus status,
            @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            @AuthenticationPrincipal UserPrincipal principal) {
        PaginatedResponse<StudentAssignmentResponse> response = studentAssignmentService.getMyAssignments(
                classroomId, status, pageable, principal);
        return ResponseEntity.ok(PaginatedApiResponse.of(response, "Lấy danh sách bài tập thành công"));
    }

    @GetMapping("/{assignmentId}")
    @PreAuthorize("hasRole('SCHOOL_STUDENT')")
    @Operation(summary = "Xem chi tiết bài tập và trạng thái làm bài của học sinh")
    public ResponseEntity<ApiResponse<StudentAssignmentResponse>> getAssignmentDetail(
            @PathVariable UUID assignmentId,
            @AuthenticationPrincipal UserPrincipal principal) {
        StudentAssignmentResponse response = studentAssignmentService.getAssignmentDetail(assignmentId, principal);
        return ResponseEntity.ok(ApiResponse.success(response, "Lấy chi tiết bài tập thành công"));
    }

    @PostMapping("/{assignmentId}/start")
    @PreAuthorize("hasRole('SCHOOL_STUDENT')")
    @Operation(summary = "Bắt đầu làm bài tập (chuyển NOT_STARTED sang IN_PROGRESS và ghi nhận startedAt)")
    public ResponseEntity<ApiResponse<StudentSubmissionResponse>> startAssignment(
            @PathVariable UUID assignmentId,
            @AuthenticationPrincipal UserPrincipal principal) {
        StudentSubmissionResponse response = studentAssignmentService.startAssignment(assignmentId, principal);
        return ResponseEntity.ok(ApiResponse.success(response, "Bắt đầu làm bài tập thành công"));
    }

    @PostMapping("/{assignmentId}/quiz-session")
    @PreAuthorize("hasRole('SCHOOL_STUDENT')")
    @Operation(summary = "Mở phiên làm bài trắc nghiệm của bài tập: lần đầu tạo mới, các lần sau trả lại đúng phiên đó (thời gian tính từ lần mở đầu)")
    public ResponseEntity<ApiResponse<com.historytalk.dto.assignment.AssignmentQuizSessionResponse>> openQuizSession(
            @PathVariable UUID assignmentId,
            @AuthenticationPrincipal UserPrincipal principal) {
        var response = studentAssignmentService.openQuizSession(assignmentId, principal);
        return ResponseEntity.ok(ApiResponse.success(response, "Mở phiên làm bài thành công"));
    }

    @PostMapping("/{assignmentId}/submit")
    @PreAuthorize("hasRole('SCHOOL_STUDENT')")
    @Operation(summary = "Nộp bài tập và tự động chấm điểm trên Server (AI Chat+Exam 2 bước, Quiz, Reading, Battle Map Memory, Visual Novel)")
    public ResponseEntity<ApiResponse<StudentSubmissionResponse>> submitAssignment(
            @PathVariable UUID assignmentId,
            @RequestBody(required = false) SubmitAssignmentRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        StudentSubmissionResponse response = studentAssignmentService.submitAssignment(assignmentId, request, principal);
        return ResponseEntity.ok(ApiResponse.success(response, "Nộp bài tập thành công"));
    }

    @PostMapping("/{assignmentId}/anti-cheat/events")
    @PreAuthorize("hasRole('SCHOOL_STUDENT')")
    @Operation(summary = "Ghi nhận sự kiện rời khỏi màn hình làm bài quá 2 giây để báo cáo cho giáo viên")
    public ResponseEntity<ApiResponse<AntiCheatSummaryResponse>> logAntiCheatEvent(
            @PathVariable UUID assignmentId,
            @Valid @RequestBody LogAntiCheatEventRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AntiCheatSummaryResponse response = studentAssignmentService.logAntiCheatEvent(assignmentId, request, principal);
        return ResponseEntity.ok(ApiResponse.success(response, "Ghi nhận trạng thái giám sát thành công"));
    }

    @PostMapping("/{assignmentId}/reading/heartbeat")
    @PreAuthorize("hasRole('SCHOOL_STUDENT')")
    @Operation(summary = "Ghi nhận nhịp thời gian đọc thực tế cho CONTEXT_READING và VISUAL_NOVEL_READING (tạm dừng ngay khi học sinh rời tab)")
    public ResponseEntity<ApiResponse<ReadingHeartbeatResponse>> recordReadingHeartbeat(
            @PathVariable UUID assignmentId,
            @Valid @RequestBody ReadingHeartbeatRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        ReadingHeartbeatResponse response = studentAssignmentService.recordReadingHeartbeat(assignmentId, request, principal);
        return ResponseEntity.ok(ApiResponse.success(response, "Cập nhật thời gian đọc thành công"));
    }

    @PostMapping("/{assignmentId}/battle-map/compare")
    @PreAuthorize("hasRole('SCHOOL_STUDENT')")
    @Operation(summary = "So sánh thử lược đồ trận đánh (tối đa 3 lần, mỗi lần trừ 1.00 điểm khi nộp bài)")
    public ResponseEntity<ApiResponse<BattleMapCompareResponse>> compareBattleMap(
            @PathVariable UUID assignmentId,
            @RequestBody(required = false) BattleMapCompareRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        BattleMapCompareResponse response = studentAssignmentService.compareBattleMap(assignmentId, request, principal);
        return ResponseEntity.ok(ApiResponse.success(response, "So sánh thử lược đồ thành công"));
    }
}
