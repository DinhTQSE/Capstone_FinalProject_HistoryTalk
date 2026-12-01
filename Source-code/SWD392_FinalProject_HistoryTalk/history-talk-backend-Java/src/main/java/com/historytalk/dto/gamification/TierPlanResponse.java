package com.historytalk.dto.gamification;

import lombok.*;

import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TierPlanResponse {
    private UUID planId;
    private UUID tierId;
    private Integer durationMonths;
    private Integer price;
    private String label;
    private Integer displayOrder;
    private Boolean isActive;
}
