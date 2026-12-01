package com.historytalk.mapper.payment;

import com.historytalk.dto.payment.TierResponse;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.TierPlan;

public class TierMapper {
    /** Public tier listing: one entry per purchasable plan (tierId = planId). */
    public static TierResponse toTierResponse(TierPlan plan) {
        Tier tier = plan.getTier();
        return TierResponse.builder()
                .tierId(plan.getPlanId().toString())
                .title(tier.getTitle())
                .amount(plan.getPrice())
                .noMonth(plan.getDurationMonths())
                .limitedToken(tier.getDailyToken())
                .isActive(plan.getIsActive())
                .build();
    }
}
