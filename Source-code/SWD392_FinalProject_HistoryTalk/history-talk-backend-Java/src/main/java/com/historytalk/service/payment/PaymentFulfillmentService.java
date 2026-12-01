package com.historytalk.service.payment;

import com.historytalk.entity.enums.PaymentFulfillmentStatus;
import com.historytalk.entity.enums.PaymentOrderStatus;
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
            Tier newTier = order.getTier();

            if (user == null || user.getDeletedAt() != null) {
                throw new IllegalStateException("Người dùng của đơn hàng không tồn tại hoặc đã bị xóa");
            }
            if (newTier == null || newTier.getDeletedAt() != null) {
                throw new IllegalStateException("Gói hội viên của đơn hàng không tồn tại hoặc đã bị xóa");
            }

            // Only one paid subscription may be active: the new one replaces any active paid plan (mid-period upgrade).
            // Free-tier rows (level = 0) stay active.
            deactivateActivePaidSubscriptions(user, now);

            UserTier newSub = UserTier.builder()
                    .user(user)
                    .tier(newTier)
                    .plan(order.getPlan())
                    .paymentOrder(order)
                    .startTime(now)
                    .endTime(now.plusMonths(resolveMonths(order.getPlan())))
                    .isActive(true)
                    .build();
            userTierRepository.save(newSub);

            int currentToken = user.getToken() == null ? 0 : user.getToken();
            user.setToken(currentToken + resolveDailyToken(newTier));
            user.setLastTokenResetAt(now);
            userRepository.save(user);

            markFulfilled(order, now);
            log.info("Payment order {} fulfilled: user={}, tier={}, tokens={}",
                    order.getOrderCode(), user.getUid(), newTier.getTitle(), user.getToken());
            return true;
        } catch (Exception ex) {
            markFailed(order, ex);
            log.error("Payment order {} fulfillment failed: {}", order.getOrderCode(), ex.getMessage());
            return false;
        }
    }

    private void deactivateActivePaidSubscriptions(User user, LocalDateTime now) {
        List<UserTier> activePaid = userTierRepository.findAllActiveByUid(user.getUid(), now).stream()
                .filter(ut -> ut.getTier() != null && ut.getTier().isPaid())
                .toList();
        if (activePaid.isEmpty()) {
            return;
        }
        activePaid.forEach(ut -> {
            ut.setIsActive(false);
            ut.setEndTime(now);
        });
        userTierRepository.saveAll(activePaid);
        log.info("Deactivated {} active paid subscription(s) of user {} replaced by a new purchase",
                activePaid.size(), user.getUid());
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

    private int resolveMonths(TierPlan plan) {
        return plan == null || plan.getDurationMonths() == null || plan.getDurationMonths() <= 0 ? 1 : plan.getDurationMonths();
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
