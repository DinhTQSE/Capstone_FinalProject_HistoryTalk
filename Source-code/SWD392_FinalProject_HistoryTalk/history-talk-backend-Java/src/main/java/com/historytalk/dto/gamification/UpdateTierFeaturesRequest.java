package com.historytalk.dto.gamification;

import com.historytalk.entity.enums.FeatureCode;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.util.Set;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class UpdateTierFeaturesRequest {

    @NotNull(message = "featureCodes không được để trống")
    private Set<FeatureCode> featureCodes;
}
