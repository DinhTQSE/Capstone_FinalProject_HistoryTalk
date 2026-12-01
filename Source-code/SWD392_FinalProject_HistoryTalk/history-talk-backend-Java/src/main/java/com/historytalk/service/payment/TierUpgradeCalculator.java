package com.historytalk.service.payment;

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
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;

/**
 * Classifies a tier purchase against the user's paid chain (running + queued rows) and prices it.
 * <p>
 * Same level extends the chain (renewal); a higher level replaces it, converting the unused part of
 * every chain row into a credit: {@code credit = floor(value * remainingSeconds / totalSeconds)},
 * where value is what the row was worth when bought (amount paid + credit applied at that purchase).
 * A lower level is refused while the chain is still running.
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
     * @throws InvalidRequestException when the target is a lower level while the chain is still running
     */
    public UpgradeQuote quote(List<UserTier> paidChain, TierPlan target, LocalDateTime now) {
        int price = target.getPrice();
        if (paidChain == null || paidChain.isEmpty()) {
            return new UpgradeQuote(PurchaseKind.NEW, List.of(), price, 0, price, 0, now);
        }

        int chainLevel = paidChain.stream().mapToInt(ut -> level(ut.getTier())).max().orElse(0);
        int targetLevel = level(target.getTier());

        if (targetLevel == chainLevel) {
            LocalDateTime start = paidChain.stream().map(UserTier::getEndTime)
                    .max(Comparator.naturalOrder()).orElse(now);
            return new UpgradeQuote(PurchaseKind.RENEWAL, List.of(), price, 0, price, 0, start);
        }

        if (targetLevel < chainLevel) {
            UserTier top = paidChain.stream()
                    .filter(ut -> level(ut.getTier()) == chainLevel)
                    .max(Comparator.comparing(UserTier::getEndTime))
                    .orElse(paidChain.get(0));
            throw new InvalidRequestException(
                    "Không thể chuyển xuống gói thấp hơn khi gói hiện tại còn hạn. Gói hiện tại: '"
                            + (top.getTier() != null ? top.getTier().getTitle() : "unknown")
                            + "', hết hạn " + DateTimeFormatter.ISO_INSTANT.format(top.getEndTime().atZone(ZoneOffset.UTC).toInstant()) + ".");
        }

        int credit = paidChain.stream().mapToInt(ut -> credit(ut, now)).sum();
        if (credit < price) {
            return new UpgradeQuote(PurchaseKind.UPGRADE, List.copyOf(paidChain), price, credit, price - credit, 0, now);
        }
        // Credit covers the whole price: the excess is converted into extra days of the target plan.
        long planDays = ChronoUnit.DAYS.between(now, now.plusMonths(target.getDurationMonths()));
        int bonusDays = (int) ((long) (credit - price) * planDays / price);
        return new UpgradeQuote(PurchaseKind.UPGRADE, List.copyOf(paidChain), price, credit, 0, bonusDays, now);
    }

    private static int level(Tier tier) {
        return tier == null || tier.getLevel() == null ? 0 : tier.getLevel();
    }
}
