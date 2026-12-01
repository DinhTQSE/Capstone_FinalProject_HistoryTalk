package com.historytalk.dto.payment;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Price preview for buying a tier. When {@code upgrade} is true the user's active paid plan
 * is replaced and its unused part is deducted as {@code creditAmount}.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpgradeQuoteResponse {
    private String currentTierId;

    private String currentTierTitle;

    private Integer currentTierNoMonth;

    private String currentEndTime;

    private String targetTierId;

    private String targetTierTitle;

    private Integer targetTierNoMonth;

    private Integer originalAmount;

    private Integer creditAmount;

    private Integer amountToPay;

    private Boolean upgrade;

    /** NEW, RENEWAL or UPGRADE. */
    private String kind;

    private String targetPlanId;

    private String targetTierCode;

    /** When the purchased period starts (ISO-8601, UTC). */
    private String startTime;

    /** Free days added when the credit exceeds the plan price; 0 otherwise. */
    private Integer bonusDays;

    /** Days left until the end of the whole paid chain (partial days rounded up); null without a paid plan. */
    private Integer currentDaysRemaining;
}
