package com.historytalk.dto.assignment;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BattleMapCompareResponse {

    @Schema(description = "Độ chính xác (%) của bản vẽ hiện tại (0.00 - 100.00)")
    private BigDecimal mapAccuracyPercent;

    @Schema(description = "Kết quả đối chiếu chi tiết (matches, missedIds, extraIds, answerCount, attemptCount)")
    private Object mapResult;

    @Schema(description = "Số lần so sánh thử đã sử dụng")
    private Integer mapCompareCount;

    @Schema(description = "Số lần so sánh thử tối đa cho phép (3)")
    private Integer maxCompareCount;

    @Schema(description = "Điểm trừ cho mỗi lần so sánh thử (1.00)")
    private BigDecimal penaltyPerCompare;

    @Schema(description = "Điểm dự kiến trên thang 10 nếu nộp ngay (đã trừ điểm phạt so sánh)")
    private BigDecimal estimatedScore;
}
