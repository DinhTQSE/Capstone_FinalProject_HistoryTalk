package com.historytalk.service.payment;

import com.historytalk.entity.payment.PaymentOrder;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.TierPlan;
import com.historytalk.entity.payment.UserTier;
import com.historytalk.exception.InvalidRequestException;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TierUpgradeCalculatorTest {

    private final TierUpgradeCalculator calc = new TierUpgradeCalculator();

    @Test
    void rankFollowsTierLevel() {
        assertThat(calc.rank(tier("FREE", 0))).isEqualTo(0);
        assertThat(calc.rank(tier("Plus", 1))).isEqualTo(1);
        assertThat(calc.rank(tier("pro", 2))).isEqualTo(2);
        assertThat(calc.rank(null)).isEqualTo(-1);
    }

    @Test
    void plusMonthlyToProMonthlyHalfwayCredits24500() {
        UserTier sub = sub(plan("plus", 1, 49_000, 1), order(49_000, null),
                at(2026, 11, 1), at(2026, 12, 1));
        UpgradeQuote q = calc.quote(sub, plan("pro", 2, 99_000, 1), at(2026, 11, 16));
        assertThat(q.originalAmount()).isEqualTo(99_000);
        assertThat(q.creditAmount()).isEqualTo(24_500);
        assertThat(q.amountToPay()).isEqualTo(74_500);
        assertThat(q.replacedSubscription()).isSameAs(sub);
    }

    @Test
    void plusYearlyToProYearlyCredits250183() {
        UserTier sub = sub(plan("plus", 1, 499_000, 12), order(499_000, null),
                at(2026, 1, 1), at(2027, 1, 1));
        UpgradeQuote q = calc.quote(sub, plan("pro", 2, 999_000, 12), at(2026, 7, 2));
        assertThat(q.creditAmount()).isEqualTo(250_183);
        assertThat(q.amountToPay()).isEqualTo(748_817);
    }

    @Test
    void plusYearlyToProMonthlyRejectedWhenCreditCoversPrice() {
        UserTier sub = sub(plan("plus", 1, 499_000, 12), order(499_000, null),
                at(2026, 1, 1), at(2027, 1, 1));
        assertThatThrownBy(() -> calc.quote(sub, plan("pro", 2, 99_000, 1), at(2026, 7, 2)))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void previouslyUpgradedSubscriptionValuedAtPaidPlusCredit() {
        UserTier sub = sub(plan("pro", 2, 99_000, 1), order(74_500, 24_500),
                at(2026, 11, 16), at(2026, 12, 16));
        assertThat(calc.subscriptionValue(sub)).isEqualTo(99_000);
        UpgradeQuote q = calc.quote(sub, plan("pro", 2, 999_000, 12), at(2026, 12, 1));
        assertThat(q.creditAmount()).isEqualTo(49_500);
        assertThat(q.amountToPay()).isEqualTo(949_500);
    }

    @Test
    void sameRankLongerDurationIsUpgrade() {
        UserTier plusMonthly = sub(plan("plus", 1, 49_000, 1), null, at(2026, 11, 1), at(2026, 12, 1));
        assertThat(calc.isUpgrade(plusMonthly, plan("plus", 1, 499_000, 12))).isTrue();
    }

    @Test
    void downgradeAndSamePlanRejected() {
        UserTier pro = sub(plan("pro", 2, 99_000, 1), order(99_000, null), at(2026, 11, 1), at(2026, 12, 1));
        assertThatThrownBy(() -> calc.quote(pro, plan("plus", 1, 49_000, 1), at(2026, 11, 16)))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> calc.quote(pro, plan("pro", 2, 99_000, 1), at(2026, 11, 16)))
                .isInstanceOf(InvalidRequestException.class);
        // Pro monthly -> Plus yearly: longer but lower level -> rejected
        assertThatThrownBy(() -> calc.quote(pro, plan("plus", 1, 499_000, 12), at(2026, 11, 16)))
                .isInstanceOf(InvalidRequestException.class);
        // Plus yearly -> Plus monthly: same level but shorter -> not an upgrade
        UserTier plusYearly = sub(plan("plus", 1, 499_000, 12), null, at(2026, 1, 1), at(2027, 1, 1));
        assertThat(calc.isUpgrade(plusYearly, plan("plus", 1, 49_000, 1))).isFalse();
    }

    @Test
    void noCurrentPaidSubscriptionMeansFullPrice() {
        UpgradeQuote q = calc.quote(null, plan("pro", 2, 99_000, 1), at(2026, 11, 16));
        assertThat(q.creditAmount()).isZero();
        assertThat(q.amountToPay()).isEqualTo(99_000);
        assertThat(q.replacedSubscription()).isNull();
    }

    @Test
    void creditIsZeroAfterEndTimeAndWhenPeriodIsEmpty() {
        UserTier ended = sub(plan("plus", 1, 49_000, 1), order(49_000, null), at(2026, 11, 1), at(2026, 12, 1));
        assertThat(calc.credit(ended, at(2026, 12, 5))).isZero();
        UserTier empty = sub(plan("plus", 1, 49_000, 1), order(49_000, null), at(2026, 11, 1), at(2026, 11, 1));
        assertThat(calc.credit(empty, at(2026, 11, 1))).isZero();
    }

    @Test
    void subscriptionWithoutOrderFallsBackToPlanPrice() {
        UserTier sub = sub(plan("plus", 1, 49_000, 1), null, at(2026, 11, 1), at(2026, 12, 1));
        assertThat(calc.subscriptionValue(sub)).isEqualTo(49_000);
    }

    private static LocalDateTime at(int y, int m, int d) {
        return LocalDateTime.of(y, m, d, 0, 0);
    }

    private static Tier tier(String title, int level) {
        return Tier.builder()
                .tierId(UUID.randomUUID())
                .title(title)
                .level(level)
                .dailyToken(1_000)
                .isActive(true)
                .build();
    }

    private static TierPlan plan(String title, int level, int price, int months) {
        return TierPlan.builder()
                .planId(UUID.randomUUID())
                .tier(tier(title, level))
                .price(price)
                .durationMonths(months)
                .isActive(true)
                .build();
    }

    private static PaymentOrder order(int amount, Integer upgradeCredit) {
        return PaymentOrder.builder()
                .orderId(UUID.randomUUID())
                .amount(amount)
                .upgradeCreditAmount(upgradeCredit)
                .build();
    }

    private static UserTier sub(TierPlan plan, PaymentOrder order, LocalDateTime start, LocalDateTime end) {
        return UserTier.builder()
                .id(UUID.randomUUID())
                .tier(plan.getTier())
                .plan(plan)
                .paymentOrder(order)
                .startTime(start)
                .endTime(end)
                .isActive(true)
                .build();
    }
}
