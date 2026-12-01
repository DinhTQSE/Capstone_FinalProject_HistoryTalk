package com.historytalk.service.payment;

import com.historytalk.entity.payment.PaymentOrder;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.TierPlan;
import com.historytalk.entity.payment.UserTier;
import com.historytalk.exception.InvalidRequestException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Ranks tiers and prices a mid-period upgrade.
 * <p>
 * The unused part of the current paid subscription is converted into a credit:
 * {@code credit = floor(value * remainingSeconds / totalSeconds)}, where value is what the
 * subscription was worth when bought (amount paid + credit applied at that purchase).
 * The user pays {@code target.price - credit}.
 */
@Component
public class TierUpgradeCalculator {

    /** Level of a tier; a missing tier is -1 (not upgradable). */
    public int rank(Tier tier) {
        return tier == null || tier.getLevel() == null ? -1 : tier.getLevel();
    }

    /** A higher level, or the same level with a longer duration. Downgrades are never upgrades. */
    public boolean isUpgrade(UserTier current, TierPlan target) {
        int currentRank = rank(current.getTier());
        int targetRank = rank(target.getTier());
        if (currentRank < 0 || targetRank < 0) {
            return false;
        }
        if (targetRank != currentRank) {
            return targetRank > currentRank;
        }
        return target.getDurationMonths() > months(current);
    }

    /** What the subscription was worth when bought: amount paid + upgrade credit applied to it. */
    public int subscriptionValue(UserTier sub) {
        PaymentOrder order = sub.getPaymentOrder();
        if (order != null && order.getAmount() != null) {
            int credit = order.getUpgradeCreditAmount() == null ? 0 : order.getUpgradeCreditAmount();
            return order.getAmount() + credit;
        }
        return sub.getPlan() == null ? 0 : sub.getPlan().getPrice();
    }

    /** Prorated value of the unused part of the subscription at {@code now}, rounded down to 1 VND. */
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
     * Prices buying {@code target}. With no current paid subscription it is a plain full-price purchase.
     *
     * @throws InvalidRequestException when the target is not an upgrade, or the credit already covers it
     */
    public UpgradeQuote quote(UserTier currentPaidSub, TierPlan target, LocalDateTime now) {
        int price = target.getPrice();
        if (currentPaidSub == null) {
            return new UpgradeQuote(null, price, 0, price);
        }

        Tier current = currentPaidSub.getTier();
        if (!isUpgrade(currentPaidSub, target)) {
            throw new InvalidRequestException(
                    "Bạn chỉ có thể nâng cấp lên gói cao hơn (hoặc gói dài hạn hơn cùng cấp). Gói hiện tại: '"
                            + (current != null ? current.getTitle() : "unknown") + "'.");
        }

        int credit = credit(currentPaidSub, now);
        if (credit >= price) {
            throw new InvalidRequestException(
                    "Giá trị còn lại của gói hiện tại (" + credit + " VND) đã đủ để chi trả cho gói '" + target.getTier().getTitle()
                            + "'. Vui lòng chọn gói dài hạn hơn.");
        }
        return new UpgradeQuote(currentPaidSub, price, credit, price - credit);
    }

    private int months(UserTier sub) {
        return sub.getPlan() == null ? 0 : sub.getPlan().getDurationMonths();
    }
}
