package com.historytalk.dto.assignment;

import com.historytalk.entity.enums.AssignmentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UpdateAssignmentRequest {

    @Size(min = 3, max = 255, message = "Tiêu đề bài tập từ 3 đến 255 ký tự")
    @Schema(description = "Tiêu đề bài tập", example = "Tìm hiểu Bối cảnh Chiến thắng Bạch Đằng 938 (Gia hạn)")
    private String title;

    @Schema(description = "Mô tả / Lời dặn dò của giáo viên")
    private String description;

    @Schema(description = "Hạn nộp mới", example = "2026-10-28T23:59:59")
    private LocalDateTime deadline;

    @Schema(description = "Số lượng tiêu chuẩn yêu cầu để đạt điểm tối đa (thang 10)", example = "10")
    private Integer minRequirement;

    @Min(value = 3, message = "Số câu vấn đáp tối thiểu là 3")
    @Max(value = 10, message = "Số câu vấn đáp tối đa là 10")
    @Schema(description = "Số câu hỏi vấn đáp Bước 2 cho bài tập AI_CHAT_ROLEPLAY (3–10)", example = "5")
    private Integer examQuestionCount;

    @Min(value = 0, message = "Thời gian làm bài không được âm (0 để bỏ giới hạn, hoặc 60–10800 giây)")
    @Max(value = 10800, message = "Thời gian làm bài tối đa là 10800 giây (180 phút)")
    @Schema(description = "Giới hạn thời gian làm bài cho QUIZ_TEST tính bằng giây (60–10800; gửi 0 để bỏ giới hạn)", example = "900")
    private Integer timeLimitSeconds;

    @Schema(description = "Trạng thái bài tập: ACTIVE, CANCELLED, ARCHIVED", example = "ACTIVE")
    private AssignmentStatus status;
}
