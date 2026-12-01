package com.historytalk.dto.gamification;

import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FeatureResponse {
    private String code;
    private String name;
    private String description;
    private Integer displayOrder;
}
