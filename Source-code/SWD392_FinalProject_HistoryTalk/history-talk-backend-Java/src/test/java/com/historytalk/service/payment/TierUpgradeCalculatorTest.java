package com.historytalk.service.payment;

import com.historytalk.entity.payment.PaymentOrder;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.TierPlan;
import com.historytalk.entity.payment.UserTier;
import com.historytalk.exception.InvalidRequestException;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TierUpgradeCalculatorTest {

    private static final Tier PLUS = tier("PLUS", 1);
    private static final Tier PRO = tier("PRO", 2);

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
    void sameLevelRenewalStartsAfterLastQueuedRow() {
        var running = sub(plan(PLUS, 1, 49_000), order(49_000, null), at(2026, 11, 1), at(2026, 12, 1));
        var queued = sub(plan(PLUS, 1, 49_000), order(49_000, null), at(2026, 12, 1), at(2027, 1, 1));
        UpgradeQuote q = calc.quote(List.of(running, queued), plan(PLUS, 12, 499_000), at(2026, 11, 16));
        assertThat(q.kind()).isEqualTo(PurchaseKind.RENEWAL);
        assertThat(q.creditAmount()).isZero();
        assertThat(q.amountToPay()).isEqualTo(499_000);
        assertThat(q.startTime()).isEqualTo(at(2027, 1, 1));
        assertThat(q.replacedSubscriptions()).isEmpty();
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
    void lowerLevelWhileRunningIsRefused() {
        UserTier pro = sub(plan(PRO, 1, 99_000), order(99_000, null), at(2026, 11, 1), at(2026, 12, 1));
        assertThatThrownBy(() -> calc.quote(List.of(pro), plan(PLUS, 1, 49_000), at(2026, 11, 16)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("thấp hơn")
                .hasMessageContaining("2026-12-01T00:00:00Z");
    }

    @Test
    void plusYearlyToProYearlyCredits250183() {
        UserTier sub = sub(plan(PLUS, 12, 499_000), order(499_000, null), at(2026, 1, 1), at(2027, 1, 1));
        UpgradeQuote q = calc.quote(List.of(sub), plan(PRO, 12, 999_000), at(2026, 7, 2));
        assertThat(q.creditAmount()).isEqualTo(250_183);
        assertThat(q.amountToPay()).isEqualTo(748_817);
    }

    private List<UserTier> plusYearlyChain() {
        var running = sub(plan(PLUS, 12, 300_900), order(300_900, null), at(2027, 1, 1), at(2028, 1, 1));
        var queued = sub(plan(PLUS, 12, 300_900), order(300_900, null), at(2028, 1, 1), at(2029, 1, 1));
        return List.of(running, queued);
    }

    @Test
    void excessCreditBecomesBonusDaysOnYearlyPro() {
        UpgradeQuote q = calc.quote(plusYearlyChain(), plan(PRO, 12, 530_400), at(2027, 2, 1));
        assertThat(q.creditAmount()).isEqualTo(576_244);
        assertThat(q.amountToPay()).isZero();
        assertThat(q.bonusDays()).isEqualTo(31);
        assertThat(q.kind()).isEqualTo(PurchaseKind.UPGRADE);
    }

    @Test
    void excessCreditOnMonthlyProGivesMoreDays() {
        UpgradeQuote q = calc.quote(plusYearlyChain(), plan(PRO, 1, 52_000), at(2027, 2, 1));
        assertThat(q.amountToPay()).isZero();
        assertThat(q.bonusDays()).isEqualTo(282);
    }

    @Test
    void creditEqualToPriceIsFreeWithZeroBonus() {
        UserTier sub = sub(plan(PLUS, 1, 49_000), order(49_000, null), at(2026, 11, 1), at(2026, 12, 1));
        UpgradeQuote q = calc.quote(List.of(sub), plan(PRO, 1, 24_500), at(2026, 11, 16));
        assertThat(q.creditAmount()).isEqualTo(24_500);
        assertThat(q.amountToPay()).isZero();
        assertThat(q.bonusDays()).isZero();
    }

    @Test
    void creditBelowPriceKeepsPaying() {
        UserTier sub = sub(plan(PLUS, 1, 49_000), order(49_000, null), at(2026, 11, 1), at(2026, 12, 1));
        UpgradeQuote q = calc.quote(List.of(sub), plan(PRO, 1, 99_000), at(2026, 11, 16));
        assertThat(q.amountToPay()).isEqualTo(74_500);
        assertThat(q.bonusDays()).isZero();
    }

    @Test
    void newAndRenewalHaveNoBonusDays() {
        assertThat(calc.quote(List.of(), plan(PRO, 1, 99_000), at(2026, 11, 16)).bonusDays()).isZero();
        UserTier sub = sub(plan(PLUS, 1, 49_000), order(49_000, null), at(2026, 11, 1), at(2026, 12, 1));
        assertThat(calc.quote(List.of(sub), plan(PLUS, 1, 49_000), at(2026, 11, 16)).bonusDays()).isZero();
    }

    @Test
    void rowWithBonusDaysValuedOverItsRealLength() {
        UserTier pro = sub(plan(PRO, 12, 530_400), order(0, 576_244), at(2027, 2, 1), at(2028, 3, 3));
        LocalDateTime now = at(2027, 8, 17);
        long total = java.time.Duration.between(pro.getStartTime(), pro.getEndTime()).getSeconds();
        long remaining = java.time.Duration.between(now, pro.getEndTime()).getSeconds();
        assertThat(calc.credit(pro, now)).isEqualTo((int) (576_244L * remaining / total));
        assertThat(calc.credit(pro, now)).isBetween(280_000, 296_000);
    }

    @Test
    void previouslyUpgradedSubscriptionValuedAtPaidPlusCredit() {
        UserTier sub = sub(plan(PRO, 1, 99_000), order(74_500, 24_500), at(2026, 11, 16), at(2026, 12, 16));
        assertThat(calc.subscriptionValue(sub)).isEqualTo(99_000);
        UpgradeQuote q = calc.quote(List.of(sub), plan(tier("MAX", 3), 12, 999_000), at(2026, 12, 1));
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

    private static Tier tier(String code, int level) {
        return Tier.builder()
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
