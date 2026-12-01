package com.historytalk.service.payment;

import com.historytalk.entity.enums.PaymentFulfillmentStatus;
import com.historytalk.entity.enums.PaymentOrderStatus;
import com.historytalk.entity.enums.SubscriptionEndReason;
import com.historytalk.entity.payment.PaymentOrder;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.TierPlan;
import com.historytalk.entity.payment.UserTier;
import com.historytalk.entity.user.User;
import com.historytalk.entity.enums.PaymentOrderType;
import com.historytalk.entity.school.School;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.school.SchoolRepository;
import com.historytalk.repository.payment.PaymentOrderRepository;
import com.historytalk.repository.payment.UserTierRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentFulfillmentService {

    private static final int MAX_ERROR_LENGTH = 2_000;

    private final PaymentOrderRepository paymentOrderRepository;
    private final UserTierRepository userTierRepository;
    private final UserRepository userRepository;
    private final SchoolRepository schoolRepository;

    @Transactional
    public boolean fulfillPaidOrder(Long orderCode) {
        PaymentOrder order = paymentOrderRepository.findByOrderCodeForUpdate(orderCode)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy đơn thanh toán: " + orderCode));
        return fulfillLockedPaidOrder(order);
    }

    @Transactional
    public boolean fulfillLockedPaidOrder(PaymentOrder order) {
        if (order == null) {
            return false;
        }

        if (isFulfilled(order)) {
            log.info("Payment order {} already fulfilled, skipping", order.getOrderCode());
            return true;
        }

        if (order.getStatus() != PaymentOrderStatus.PAID) {
            log.warn("Payment order {} is {}, not PAID. Fulfillment skipped.",
                    order.getOrderCode(), order.getStatus());
            return false;
        }

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        markProcessing(order, now);

        try {
            if (PaymentOrderType.SCHOOL_TOKEN_TOPUP.equals(order.getOrderType())) {
                School school = order.getSchool();
                if (school == null) {
                    throw new IllegalStateException("Đơn nạp token của trường không gắn với trường học nào");
                }
                long addTokens = order.getTopupTokens() != null ? order.getTopupTokens() : 0L;
                int currentTotal = school.getTotalSchoolTokenQuota() != null ? school.getTotalSchoolTokenQuota() : 0;
                int currentUnallocated = school.getUnallocatedTokenQuota() != null ? school.getUnallocatedTokenQuota() : 0;

                school.setTotalSchoolTokenQuota(currentTotal + (int) addTokens);
                school.setUnallocatedTokenQuota(currentUnallocated + (int) addTokens);
                schoolRepository.save(school);

                markFulfilled(order, now);
                log.info("School token topup order {} fulfilled: +{} tokens to school {} (id={})",
                        order.getOrderCode(), addTokens, school.getName(), school.getId());
                return true;
            }

            Optional<UserTier> userTierForOrder = userTierRepository.findByPaymentOrder_OrderId(order.getOrderId());
            if (userTierForOrder.isPresent()) {
                markFulfilled(order, now);
                log.info("Payment order {} already has UserTier {}, marked fulfilled",
                        order.getOrderCode(), userTierForOrder.get().getId());
                return true;
            }

            User user = order.getUser();
            TierPlan plan = order.getPlan();

            if (user == null || user.getDeletedAt() != null) {
                throw new IllegalStateException("Người dùng của đơn hàng không tồn tại hoặc đã bị xóa");
            }
            if (plan == null || plan.getTier() == null) {
                throw new IllegalStateException("Gói hội viên của đơn hàng không tồn tại hoặc đã bị xóa");
            }
            Tier newTier = plan.getTier();

            // Renewal (same or lower level) queues after the last paid row; a higher level replaces the whole chain.
            List<UserTier> chain = userTierRepository.findPaidChainByUid(user.getUid(), now);
            int chainLevel = chain.stream().mapToInt(ut -> ut.getTier().getLevel()).max().orElse(-1);
            boolean replacing = chainLevel < newTier.getLevel();
            LocalDateTime start = !chain.isEmpty() && !replacing
                    ? chain.stream().map(UserTier::getEndTime).max(Comparator.naturalOrder()).orElse(now)
                    : now;

            UserTier newSub = userTierRepository.save(UserTier.builder()
                    .user(user)
                    .tier(newTier)
                    .plan(plan)
                    .paymentOrder(order)
                    .startTime(start)
                    .dailyToken(resolveDailyToken(newTier))
                    .endTime(start.plusMonths(plan.getDurationMonths()).plusDays(nullSafe(order.getBonusDays())))
                    .isActive(true)
                    .build());

            if (replacing && !chain.isEmpty()) {
                for (UserTier old : chain) {
                    old.setIsActive(false);
                    old.setEndedAt(now);
                    old.setEndedReason(SubscriptionEndReason.REPLACED);
                    old.setReplacedBy(newSub);
                    userTierRepository.save(old);
                }
                log.info("Replaced {} paid subscription row(s) of user {} by order {}",
                        chain.size(), user.getUid(), order.getOrderCode());
            }

            if (start.equals(now)) {
                int currentToken = user.getToken() == null ? 0 : user.getToken();
                user.setToken(currentToken + resolveDailyToken(newTier));
                user.setLastTokenResetAt(now);
                userRepository.save(user);
            }

            markFulfilled(order, now);
            log.info("Payment order {} fulfilled: user={}, tier={}, start={}, tokens={}",
                    order.getOrderCode(), user.getUid(), newTier.getTitle(), start, user.getToken());
            return true;
        } catch (Exception ex) {
            markFailed(order, ex);
            log.error("Payment order {} fulfillment failed: {}", order.getOrderCode(), ex.getMessage());
            return false;
        }
    }

    private void markProcessing(PaymentOrder order, LocalDateTime now) {
        order.setFulfillmentStatus(PaymentFulfillmentStatus.PROCESSING);
        order.setFulfillmentLockedAt(now);
        order.setFulfillmentAttempts(nullSafe(order.getFulfillmentAttempts()) + 1);
        order.setFulfillmentError(null);
        paymentOrderRepository.save(order);
    }

    private void markFulfilled(PaymentOrder order, LocalDateTime now) {
        order.setFulfillmentStatus(PaymentFulfillmentStatus.FULFILLED);
        order.setFulfilledAt(now);
        order.setFulfillmentLockedAt(null);
        order.setFulfillmentError(null);
        paymentOrderRepository.save(order);
    }

    private void markFailed(PaymentOrder order, Exception ex) {
        order.setFulfillmentStatus(PaymentFulfillmentStatus.FAILED);
        order.setFulfillmentLockedAt(null);
        order.setFulfillmentError(truncate(ex.getMessage()));
        paymentOrderRepository.save(order);
    }

    private boolean isFulfilled(PaymentOrder order) {
        return order.getFulfillmentStatus() == PaymentFulfillmentStatus.FULFILLED
                && order.getFulfilledAt() != null;
    }

    private int resolveDailyToken(Tier tier) {
        return tier.getDailyToken() == null ? 0 : tier.getDailyToken();
    }

    private int nullSafe(Integer value) {
        return value == null ? 0 : value;
    }

    private String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= MAX_ERROR_LENGTH ? value : value.substring(0, MAX_ERROR_LENGTH);
    }
}
