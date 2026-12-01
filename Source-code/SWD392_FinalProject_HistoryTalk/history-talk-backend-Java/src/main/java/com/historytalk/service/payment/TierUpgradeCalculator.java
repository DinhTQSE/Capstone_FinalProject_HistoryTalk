package com.historytalk.service.payment;

import com.historytalk.entity.enums.FeatureCode;
import com.historytalk.entity.payment.PaymentOrder;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.TierPlan;
import com.historytalk.entity.payment.UserTier;
import com.historytalk.exception.InvalidRequestException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Classifies a tier purchase against the user's paid chain (running + queued rows) and prices it.
 * <p>
 * Buying ahead is not allowed: while a paid chain runs, only a tier whose features strictly contain the
 * current tier's features is accepted. It replaces the chain, converting the unused part of
 * every chain row into a credit: {@code credit = floor(value * remainingSeconds / totalSeconds)},
 * where value is what the row was worth when bought (amount paid + credit applied at that purchase).
 * Anything else is refused until the chain has expired.
 */
@Component
public class TierUpgradeCalculator {

    /** What the subscription was worth when bought: amount paid + upgrade credit applied to it. */
    public int subscriptionValue(UserTier sub) {
        PaymentOrder order = sub.getPaymentOrder();
        if (order != null && order.getAmount() != null) {
            int credit = order.getUpgradeCreditAmount() == null ? 0 : order.getUpgradeCreditAmount();
            return order.getAmount() + credit;
        }
        return sub.getPlan() == null ? 0 : sub.getPlan().getPrice();
    }

    /**
     * Prorated value of the unused part of the subscription at {@code now}, rounded down to 1 VND.
     * A queued row ({@code now} before its start) is worth its full value.
     */
    public int credit(UserTier sub, LocalDateTime now) {
        long total = Duration.between(sub.getStartTime(), sub.getEndTime()).getSeconds();
        if (total <= 0) {
            return 0;
        }
        long remaining = Duration.between(now, sub.getEndTime()).getSeconds();
        remaining = Math.max(0, Math.min(remaining, total));
        return (int) (subscriptionValue(sub) * remaining / total);
    }

    /**
     * Classifies and prices buying {@code target} on top of {@code paidChain}.
     *
     * @param paidChain paid rows running or queued, as returned by {@code findPaidChainByUid}
     * @throws InvalidRequestException when the target is not a strict feature superset, or the credit already covers the price
     */
    public UpgradeQuote quote(List<UserTier> paidChain, TierPlan target, LocalDateTime now) {
        int price = target.getPrice();
        if (paidChain == null || paidChain.isEmpty()) {
            return new UpgradeQuote(PurchaseKind.NEW, List.of(), price, 0, price, now);
        }

        UserTier top = paidChain.stream()
                .max(Comparator.comparingInt((UserTier ut) -> level(ut.getTier()))
                        .thenComparing(UserTier::getEndTime))
                .orElse(paidChain.get(0));
        Set<FeatureCode> current = featuresOf(top.getTier());
        Set<FeatureCode> targetFeatures = featuresOf(target.getTier());
        if (!(targetFeatures.containsAll(current) && targetFeatures.size() > current.size())) {
            LocalDateTime chainEnd = paidChain.stream().map(UserTier::getEndTime)
                    .max(Comparator.naturalOrder()).orElse(now);
            throw new InvalidRequestException(
                    "Gói hiện tại còn hạn đến "
                            + DateTimeFormatter.ISO_INSTANT.format(chainEnd.atZone(ZoneOffset.UTC).toInstant())
                            + ". Bạn chỉ có thể nâng cấp lên gói có nhiều tính năng hơn, "
                            + "hoặc mua gói mới sau khi gói hiện tại hết hạn.");
        }

        int credit = paidChain.stream().mapToInt(ut -> credit(ut, now)).sum();
        if (credit >= price) {
            throw new InvalidRequestException(
                    "Giá trị còn lại của gói hiện tại (" + credit + " VND) đã đủ để chi trả cho gói '" + target.getTier().getTitle()
                            + "'. Vui lòng chọn gói dài hạn hơn.");
        }
        return new UpgradeQuote(PurchaseKind.UPGRADE, List.copyOf(paidChain), price, credit, price - credit, now);
    }

    private static Set<FeatureCode> featuresOf(Tier tier) {
        return tier == null || tier.getFeatures() == null ? Set.of() : tier.getFeatures();
    }

    private static int level(Tier tier) {
        return tier == null || tier.getLevel() == null ? 0 : tier.getLevel();
    }
}
