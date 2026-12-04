package com.historytalk.dto.assignment;

import com.historytalk.entity.enums.AntiCheatEventType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AntiCheatEventLogResponse {

    @Schema(description = "ID bản ghi log chống gian lận")
    private UUID logId;

    @Schema(description = "Loại sự kiện: TAB_SWITCH, WINDOW_BLUR, PAGE_LEAVE")
    private AntiCheatEventType eventType;

    @Schema(description = "Thời điểm học sinh rời màn hình (UTC)")
    private LocalDateTime leftAt;

    @Schema(description = "Thời điểm học sinh quay lại màn hình (UTC)")
    private LocalDateTime returnedAt;

    @Schema(description = "Tổng thời gian rời màn hình tính từ leftAt (giây)")
    private Integer awayDurationSeconds;

    @Schema(description = "Thời điểm hệ thống ghi nhận log")
    private LocalDateTime createdAt;
}
