package com.historytalk.dto.assignment;

import com.historytalk.entity.enums.AntiCheatEventType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.time.Instant;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LogAntiCheatEventRequest {

    @Schema(description = "Loại sự kiện rời màn hình: TAB_SWITCH, WINDOW_BLUR, PAGE_LEAVE", example = "TAB_SWITCH")
    private AntiCheatEventType eventType;

    @NotNull(message = "Thời điểm rời tab (leftAt) không được để trống")
    @Schema(description = "Thời điểm bắt đầu rời màn hình làm bài (ISO-8601 UTC)", example = "2026-12-04T10:00:00Z")
    private Instant leftAt;

    @Schema(description = "Thời điểm quay lại màn hình làm bài (ISO-8601 UTC, có thể null nếu đóng tab)", example = "2026-12-04T10:00:15Z")
    private Instant returnedAt;

    @NotNull(message = "Thời gian rời màn hình (awayDurationMs) không được để trống")
    @Min(value = 0, message = "awayDurationMs không được âm")
    @Schema(description = "Tổng thời gian rời màn hình tính bằng millisecond kể từ leftAt", example = "15000")
    private Long awayDurationMs;
}
