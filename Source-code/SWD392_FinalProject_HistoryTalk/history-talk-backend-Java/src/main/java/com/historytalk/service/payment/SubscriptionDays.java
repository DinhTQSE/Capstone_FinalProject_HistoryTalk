package com.historytalk.service.payment;

import java.time.Duration;
import java.time.LocalDateTime;

/** Whole-day arithmetic for subscription periods. */
final class SubscriptionDays {

    private static final long SECONDS_PER_DAY = 86_400L;

    private SubscriptionDays() {
    }

    /** Days left until {@code end}, partial days rounded up; 0 once it has passed; null when there is no end. */
    static Integer remaining(LocalDateTime end, LocalDateTime now) {
        if (end == null) {
            return null;
        }
        long seconds = Duration.between(now, end).getSeconds();
        if (seconds <= 0) {
            return 0;
        }
        return (int) ((seconds + SECONDS_PER_DAY - 1) / SECONDS_PER_DAY);
    }
}
