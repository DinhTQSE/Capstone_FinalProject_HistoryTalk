package com.historytalk.dto.assignment;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReadingHeartbeatRequest {

    @NotNull(message = "activeDeltaSeconds không được để trống")
    @Min(value = 0, message = "activeDeltaSeconds không được âm")
    @Schema(description = "Số giây học sinh thực sự focus đọc bài kể từ nhịp heartbeat trước", example = "10")
    private Integer activeDeltaSeconds;
}
