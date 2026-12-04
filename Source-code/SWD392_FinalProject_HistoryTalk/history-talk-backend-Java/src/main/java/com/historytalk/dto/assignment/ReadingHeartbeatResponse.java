package com.historytalk.dto.assignment;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReadingHeartbeatResponse {

    @Schema(description = "Tổng số giây đọc thực tế đã được server xác nhận")
    private Integer readingDurationSeconds;

    @Schema(description = "Số giây đọc yêu cầu để đạt 10 điểm")
    private Integer minRequirement;

    @Schema(description = "Điểm ước tính hiện tại trên thang 10")
    private BigDecimal estimatedScore;
}
