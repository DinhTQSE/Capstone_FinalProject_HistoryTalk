package com.historytalk.service.payment;

import com.historytalk.entity.payment.UserTier;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Price breakdown and timing for buying a tier plan.
 *
 * @param kind                  NEW, RENEWAL or UPGRADE
 * @param replacedSubscriptions the paid chain being replaced; empty unless the kind is UPGRADE
 * @param originalAmount        list price of the target plan (VND)
 * @param creditAmount          prorated value of the replaced subscriptions (VND); 0 unless UPGRADE
 * @param amountToPay           what the user actually pays: originalAmount - creditAmount (VND)
 * @param bonusDays             extra days added to the purchased period when the credit exceeds the price; 0 otherwise
 * @param startTime             when the purchased period starts
 */
public record UpgradeQuote(PurchaseKind kind, List<UserTier> replacedSubscriptions, int originalAmount,
                           int creditAmount, int amountToPay, int bonusDays, LocalDateTime startTime) {
}
