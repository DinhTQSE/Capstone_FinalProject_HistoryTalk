package com.historytalk.dto.school;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateSchoolTokenPurchaseRequest {

    @NotNull(message = "Số lượng token mua thêm không được để trống")
    @Min(value = 100_000, message = "Số lượng token mua thêm tối thiểu là 100.000 tokens")
    @Max(value = 1_000_000_000L, message = "Số lượng token mua thêm tối đa là 1.000.000.000 tokens mỗi đơn")
    private Long tokens;
}
