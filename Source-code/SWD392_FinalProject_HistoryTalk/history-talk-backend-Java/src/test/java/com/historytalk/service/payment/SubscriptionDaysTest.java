package com.historytalk.service.payment;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class SubscriptionDaysTest {

    private static LocalDateTime at(int y, int m, int d) {
        return LocalDateTime.of(y, m, d, 0, 0);
    }

    private static LocalDateTime at(int y, int m, int d, int h, int min) {
        return LocalDateTime.of(y, m, d, h, min);
    }

    @Test
    void partialDayRoundsUp() {
        assertThat(SubscriptionDays.remaining(at(2026, 12, 2, 3, 0), at(2026, 12, 2, 0, 0))).isEqualTo(1);
    }

    @Test
    void pastEndIsZero() {
        assertThat(SubscriptionDays.remaining(at(2026, 12, 1), at(2026, 12, 2))).isZero();
    }

    @Test
    void nullEndIsNull() {
        assertThat(SubscriptionDays.remaining(null, at(2026, 12, 2))).isNull();
    }

    @Test
    void exactDays() {
        assertThat(SubscriptionDays.remaining(at(2026, 12, 31), at(2026, 12, 1))).isEqualTo(30);
    }
}
