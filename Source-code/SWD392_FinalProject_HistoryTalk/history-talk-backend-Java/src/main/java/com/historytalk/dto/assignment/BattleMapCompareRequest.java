package com.historytalk.dto.assignment;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BattleMapCompareRequest {

    @Schema(description = "Dữ liệu lược đồ học sinh vẽ hiện tại để so sánh thử")
    private Object battleMapAttempt;

    @Schema(description = "Tỷ lệ khung hình (width/height) của ảnh nền bản đồ khi học sinh vẽ")
    private Double battleMapAspect;
}
