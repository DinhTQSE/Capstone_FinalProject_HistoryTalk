package com.historytalk.dto.payment;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** One row of the customer's subscription timeline (times are ISO-8601 UTC). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SubscriptionResponse {
    private String id;
    private String tierCode;
    private String tierTitle;
    /** Null for the free plan. */
    private String planId;
    private Integer durationMonths;
    private String startTime;
    /** Null for the free plan (never expires). */
    private String endTime;
    /** SCHEDULED, ACTIVE, EXPIRED, REPLACED or CANCELLED. */
    private String status;
    private String endedAt;
    private String endedReason;
    private String replacedById;
    private Long orderCode;
}
