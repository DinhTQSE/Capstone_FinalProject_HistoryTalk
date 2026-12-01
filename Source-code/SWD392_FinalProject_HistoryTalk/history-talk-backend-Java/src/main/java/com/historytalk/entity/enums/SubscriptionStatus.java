package com.historytalk.entity.enums;

import com.historytalk.entity.payment.UserTier;

import java.time.LocalDateTime;

/** Lifecycle state of a user subscription row, derived from its times and end reason. */
public enum SubscriptionStatus {
    SCHEDULED,
    ACTIVE,
    EXPIRED,
    REPLACED,
    CANCELLED;

    public static SubscriptionStatus of(UserTier ut, LocalDateTime now) {
        if (ut.getEndedReason() != null) {
            return ut.getEndedReason() == SubscriptionEndReason.REPLACED ? REPLACED : CANCELLED;
        }
        if (ut.getStartTime() != null && ut.getStartTime().isAfter(now)) {
            return SCHEDULED;
        }
        if (ut.getEndTime() != null && !ut.getEndTime().isAfter(now)) {
            return EXPIRED;
        }
        return ACTIVE;
    }
}
