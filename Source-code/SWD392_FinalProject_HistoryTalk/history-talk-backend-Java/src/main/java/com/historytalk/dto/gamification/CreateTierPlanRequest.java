package com.historytalk.dto.gamification;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CreateTierPlanRequest {

    @NotNull(message = "tierId không được để trống")
    private UUID tierId;

    @NotNull(message = "durationMonths không được để trống")
    @Min(value = 1, message = "durationMonths phải >= 1")
    private Integer durationMonths;

    @NotNull(message = "price không được để trống")
    @Min(value = 1, message = "price phải >= 1")
    private Integer price;

    private String label;

    private Integer displayOrder = 0;

    private Boolean isActive = true;
}
