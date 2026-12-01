package com.historytalk.service.payment;

import com.historytalk.entity.enums.FeatureCode;
import com.historytalk.entity.payment.PaymentOrder;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.TierPlan;
import com.historytalk.entity.payment.UserTier;
import com.historytalk.exception.InvalidRequestException;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TierUpgradeCalculatorTest {

    private static final Tier PLUS = tier("PLUS", 1, FeatureCode.VIDEO, FeatureCode.CHAT);
    private static final Tier PRO = tier("PRO", 2, FeatureCode.VIDEO, FeatureCode.CHAT, FeatureCode.EXAM);

    private final TierUpgradeCalculator calc = new TierUpgradeCalculator();

    @Test
    void emptyChainIsNewAtFullPrice() {
        UpgradeQuote q = calc.quote(List.of(), plan(PRO, 1, 99_000), at(2026, 11, 16));
        assertThat(q.kind()).isEqualTo(PurchaseKind.NEW);
        assertThat(q.amountToPay()).isEqualTo(99_000);
        assertThat(q.creditAmount()).isZero();
        assertThat(q.startTime()).isEqualTo(at(2026, 11, 16));
        assertThat(q.replacedSubscriptions()).isEmpty();
    }

    @Test
    void sameTierWhileRunningRefused() {
        UserTier sub = sub(plan(PLUS, 1, 49_000), order(49_000, null), at(2026, 11, 1), at(2026, 12, 1));
        assertThatThrownBy(() -> calc.quote(List.of(sub), plan(PLUS, 12, 499_000), at(2026, 11, 16)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("nhiều tính năng hơn")
                .hasMessageContaining("2026-12-01T00:00:00Z");
    }

    @Test
    void supersetUpgradeAllowed() {
        UserTier sub = sub(plan(PLUS, 1, 49_000), order(49_000, null), at(2026, 11, 1), at(2026, 12, 1));
        UpgradeQuote q = calc.quote(List.of(sub), plan(PRO, 1, 99_000), at(2026, 11, 16));
        assertThat(q.kind()).isEqualTo(PurchaseKind.UPGRADE);
        assertThat(q.creditAmount()).isEqualTo(24_500);
    }

    @Test
    void equalFeatureSetsRefused() {
        Tier a = tier("PLUS", 1, FeatureCode.CHAT);
        Tier b = tier("PRO", 2, FeatureCode.CHAT);
        UserTier sub = sub(plan(a, 1, 49_000), order(49_000, null), at(2026, 11, 1), at(2026, 12, 1));
        assertThatThrownBy(() -> calc.quote(List.of(sub), plan(b, 1, 99_000), at(2026, 11, 16)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("nhiều tính năng hơn");
    }

    @Test
    void incomparableSetsRefused() {
        Tier a = tier("PLUS", 1, FeatureCode.CHAT, FeatureCode.MAP);
        Tier b = tier("PRO", 2, FeatureCode.CHAT, FeatureCode.EXAM);
        UserTier sub = sub(plan(a, 1, 49_000), order(49_000, null), at(2026, 11, 1), at(2026, 12, 1));
        assertThatThrownBy(() -> calc.quote(List.of(sub), plan(b, 1, 99_000), at(2026, 11, 16)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("nhiều tính năng hơn");
    }

    @Test
    void noChainIsNew() {
        UpgradeQuote q = calc.quote(List.of(), plan(PLUS, 1, 49_000), at(2026, 11, 16));
        assertThat(q.kind()).isEqualTo(PurchaseKind.NEW);
    }

    @Test
    void plusMonthlyToProMonthlyHalfwayCredits24500() {
        UserTier sub = sub(plan(PLUS, 1, 49_000), order(49_000, null), at(2026, 11, 1), at(2026, 12, 1));
        UpgradeQuote q = calc.quote(List.of(sub), plan(PRO, 1, 99_000), at(2026, 11, 16));
        assertThat(q.kind()).isEqualTo(PurchaseKind.UPGRADE);
        assertThat(q.originalAmount()).isEqualTo(99_000);
        assertThat(q.creditAmount()).isEqualTo(24_500);
        assertThat(q.amountToPay()).isEqualTo(74_500);
        assertThat(q.startTime()).isEqualTo(at(2026, 11, 16));
        assertThat(q.replacedSubscriptions()).containsExactly(sub);
    }

    @Test
    void upgradeCreditIncludesFullValueOfQueuedRow() {
        var running = sub(plan(PLUS, 1, 49_000), order(49_000, null), at(2026, 11, 1), at(2026, 12, 1));
        var queued = sub(plan(PLUS, 1, 49_000), order(49_000, null), at(2026, 12, 1), at(2027, 1, 1));
        UpgradeQuote q = calc.quote(List.of(running, queued), plan(PRO, 12, 999_000), at(2026, 11, 16));
        assertThat(q.kind()).isEqualTo(PurchaseKind.UPGRADE);
        assertThat(q.creditAmount()).isEqualTo(73_500);
        assertThat(q.amountToPay()).isEqualTo(925_500);
        assertThat(q.replacedSubscriptions()).containsExactly(running, queued);
    }

    @Test
    void fewerFeaturesRefused() {
        UserTier pro = sub(plan(PRO, 1, 99_000), order(99_000, null), at(2026, 11, 1), at(2026, 12, 1));
        assertThatThrownBy(() -> calc.quote(List.of(pro), plan(PLUS, 1, 49_000), at(2026, 11, 16)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("nhiều tính năng hơn")
                .hasMessageContaining("2026-12-01T00:00:00Z");
    }

    @Test
    void plusYearlyToProYearlyCredits250183() {
        UserTier sub = sub(plan(PLUS, 12, 499_000), order(499_000, null), at(2026, 1, 1), at(2027, 1, 1));
        UpgradeQuote q = calc.quote(List.of(sub), plan(PRO, 12, 999_000), at(2026, 7, 2));
        assertThat(q.creditAmount()).isEqualTo(250_183);
        assertThat(q.amountToPay()).isEqualTo(748_817);
    }

    @Test
    void creditCoveringPriceStillRefused() {
        UserTier sub = sub(plan(PLUS, 12, 499_000), order(499_000, null), at(2026, 1, 1), at(2027, 1, 1));
        assertThatThrownBy(() -> calc.quote(List.of(sub), plan(PRO, 1, 99_000), at(2026, 7, 2)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("dài hạn hơn");
    }

    @Test
    void previouslyUpgradedSubscriptionValuedAtPaidPlusCredit() {
        UserTier sub = sub(plan(PRO, 1, 99_000), order(74_500, 24_500), at(2026, 11, 16), at(2026, 12, 16));
        assertThat(calc.subscriptionValue(sub)).isEqualTo(99_000);
        UpgradeQuote q = calc.quote(List.of(sub), plan(tier("MAX", 3, FeatureCode.values()), 12, 999_000), at(2026, 12, 1));
        assertThat(q.creditAmount()).isEqualTo(49_500);
        assertThat(q.amountToPay()).isEqualTo(949_500);
    }

    @Test
    void creditIsZeroAfterEndTimeAndWhenPeriodIsEmpty() {
        UserTier ended = sub(plan(PLUS, 1, 49_000), order(49_000, null), at(2026, 11, 1), at(2026, 12, 1));
        assertThat(calc.credit(ended, at(2026, 12, 5))).isZero();
        UserTier empty = sub(plan(PLUS, 1, 49_000), order(49_000, null), at(2026, 11, 1), at(2026, 11, 1));
        assertThat(calc.credit(empty, at(2026, 11, 1))).isZero();
    }

    @Test
    void queuedRowCreditClampsToFullValue() {
        UserTier queued = sub(plan(PLUS, 1, 49_000), order(49_000, null), at(2026, 12, 1), at(2027, 1, 1));
        assertThat(calc.credit(queued, at(2026, 11, 16))).isEqualTo(49_000);
    }

    @Test
    void subscriptionWithoutOrderFallsBackToPlanPrice() {
        UserTier sub = sub(plan(PLUS, 1, 49_000), null, at(2026, 11, 1), at(2026, 12, 1));
        assertThat(calc.subscriptionValue(sub)).isEqualTo(49_000);
    }

    private static LocalDateTime at(int y, int m, int d) {
        return LocalDateTime.of(y, m, d, 0, 0);
    }

    private static Tier tier(String code, int level, FeatureCode... features) {
        return Tier.builder()
                .features(features.length == 0 ? new HashSet<>() : EnumSet.copyOf(List.of(features)))
                .tierId(UUID.randomUUID())
                .code(code)
                .title(code)
                .level(level)
                .dailyToken(1_000)
                .isActive(true)
                .build();
    }

    private static TierPlan plan(Tier tier, int months, int price) {
        return TierPlan.builder()
                .planId(UUID.randomUUID())
                .tier(tier)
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
