package com.historytalk.entity;

import com.historytalk.entity.enums.SubscriptionEndReason;
import com.historytalk.entity.enums.SubscriptionStatus;
import com.historytalk.entity.payment.UserTier;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class SubscriptionStatusTest {

    private static LocalDateTime at(int y, int m, int d) {
        return LocalDateTime.of(y, m, d, 0, 0);
    }

    private static UserTier row(LocalDateTime start, LocalDateTime end) {
        return UserTier.builder().startTime(start).endTime(end).build();
    }

    @Test
    void endedReasonWinsOverTimes() {
        UserTier ut = row(at(2026, 11, 1), at(2026, 12, 1));
        ut.setEndedReason(SubscriptionEndReason.REPLACED);
        assertThat(SubscriptionStatus.of(ut, at(2026, 11, 15))).isEqualTo(SubscriptionStatus.REPLACED);
    }

    @Test
    void cancelledReasonMapsToCancelled() {
        UserTier ut = row(at(2026, 11, 1), at(2026, 12, 1));
        ut.setEndedReason(SubscriptionEndReason.CANCELLED);
        assertThat(SubscriptionStatus.of(ut, at(2026, 11, 15))).isEqualTo(SubscriptionStatus.CANCELLED);
    }

    @Test
    void futureStartIsScheduled() {
        assertThat(SubscriptionStatus.of(row(at(2026, 12, 1), at(2027, 1, 1)), at(2026, 11, 15)))
                .isEqualTo(SubscriptionStatus.SCHEDULED);
    }

    @Test
    void insideWindowIsActive() {
        assertThat(SubscriptionStatus.of(row(at(2026, 11, 1), at(2026, 12, 1)), at(2026, 11, 15)))
                .isEqualTo(SubscriptionStatus.ACTIVE);
    }

    @Test
    void pastEndIsExpired() {
        assertThat(SubscriptionStatus.of(row(at(2026, 10, 1), at(2026, 11, 1)), at(2026, 11, 15)))
                .isEqualTo(SubscriptionStatus.EXPIRED);
    }

    @Test
    void nullEndNeverExpires() {
        assertThat(SubscriptionStatus.of(row(at(2020, 1, 1), null), at(2026, 11, 15)))
                .isEqualTo(SubscriptionStatus.ACTIVE);
    }
}
