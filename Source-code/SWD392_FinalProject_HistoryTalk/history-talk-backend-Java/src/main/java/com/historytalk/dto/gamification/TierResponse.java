package com.historytalk.dto.gamification;

import lombok.*;

import java.util.List;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TierResponse {
    private UUID tierId;
    private String code;
    private String title;
    private Integer level;
    private Integer dailyToken;
    private Boolean isActive;
    private List<TierPlanResponse> plans;
    /** Feature codes in catalog order */
    private List<String> features;
}
