package com.historytalk.dto.assignment;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AntiCheatSummaryResponse {

    @Schema(description = "ID bản ghi nộp bài")
    private UUID submissionId;

    @Schema(description = "Sự kiện vừa gửi có bị ghi nhận vi phạm (> 2 giây) hay không")
    private boolean logged;

    @Schema(description = "Tổng số lần rời màn hình quá 2 giây")
    private Integer tabSwitchCount;

    @Schema(description = "Tổng thời gian rời màn hình (giây)")
    private Integer totalAwaySeconds;
}
