package com.historytalk.service.payment;

import com.historytalk.entity.enums.PaymentFulfillmentStatus;
import com.historytalk.entity.enums.PaymentOrderStatus;
import com.historytalk.entity.payment.PaymentOrder;
import com.historytalk.entity.payment.UserTier;
import com.historytalk.repository.payment.PaymentOrderRepository;
import com.historytalk.repository.payment.UserTierRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentSchedulersTest {

    @Mock
    private PaymentOrderRepository paymentOrderRepository;

    @Mock
    private UserTierRepository userTierRepository;

    @Mock
    private PaymentFulfillmentService paymentFulfillmentService;

    @Test
    @DisplayName("WF-05 / F-10: PaymentExpiryScheduler marks an order still PENDING under its lock as EXPIRED")
    void expirePendingOrders_stillPending_marksExpired() {
        PaymentExpiryScheduler expiryScheduler = new PaymentExpiryScheduler(
                paymentOrderRepository, userTierRepository);
        PaymentOrder pendingOrder = PaymentOrder.builder()
                .orderId(UUID.randomUUID())
                .orderCode(2026111299L)
                .status(PaymentOrderStatus.PENDING)
                .expiredAt(LocalDateTime.now().minusMinutes(5))
                .build();
        when(paymentOrderRepository.findExpiredOrderCodes(eq(PaymentOrderStatus.PENDING), any(LocalDateTime.class)))
                .thenReturn(List.of(2026111299L));
        when(paymentOrderRepository.findByOrderCodeForUpdate(2026111299L)).thenReturn(Optional.of(pendingOrder));

        expiryScheduler.expirePendingOrders();

        assertThat(pendingOrder.getStatus()).isEqualTo(PaymentOrderStatus.EXPIRED);
        verify(paymentOrderRepository).save(pendingOrder);
    }

    @Test
    @DisplayName("P8: an order the webhook marked PAID between the scheduler's read and its write stays PAID")
    void expirePendingOrders_orderPaidMeanwhile_staysPaid() {
        PaymentExpiryScheduler expiryScheduler = new PaymentExpiryScheduler(
                paymentOrderRepository, userTierRepository);
        PaymentOrder paidOrder = PaymentOrder.builder()
                .orderId(UUID.randomUUID())
                .orderCode(2026111300L)
                .status(PaymentOrderStatus.PAID)
                .fulfillmentStatus(PaymentFulfillmentStatus.FULFILLED)
                .expiredAt(LocalDateTime.now().minusMinutes(5))
                .build();
        when(paymentOrderRepository.findExpiredOrderCodes(eq(PaymentOrderStatus.PENDING), any(LocalDateTime.class)))
                .thenReturn(List.of(2026111300L));
        when(paymentOrderRepository.findByOrderCodeForUpdate(2026111300L)).thenReturn(Optional.of(paidOrder));

        expiryScheduler.expirePendingOrders();

        assertThat(paidOrder.getStatus()).isEqualTo(PaymentOrderStatus.PAID);
        assertThat(paidOrder.getFulfillmentStatus()).isEqualTo(PaymentFulfillmentStatus.FULFILLED);
        verify(paymentOrderRepository, never()).save(any());
    }

    @Test
    @DisplayName("WF-05 / F-10: PaymentExpiryScheduler deactivates expired paid UserTiers")
    void expireUserTierSubscriptions_deactivatesExpiredPaidRows() {
        PaymentExpiryScheduler expiryScheduler = new PaymentExpiryScheduler(
                paymentOrderRepository, userTierRepository);
        UserTier expiredSubscription = UserTier.builder()
                .isActive(true)
                .endTime(LocalDateTime.now().minusDays(1))
                .build();
        when(userTierRepository.findExpiredPaidSubscriptions(any(LocalDateTime.class)))
                .thenReturn(List.of(expiredSubscription));

        expiryScheduler.expireUserTierSubscriptions();

        assertThat(expiredSubscription.getIsActive()).isFalse();
        verify(userTierRepository).saveAll(List.of(expiredSubscription));
    }

    @Test
    @DisplayName("WF-05 / N5: PaymentFulfillmentReconciliationScheduler retries unfulfilled PAID orders")
    void reconciliationScheduler_RetriesUnfulfilledPaidOrders() {
        PaymentFulfillmentReconciliationScheduler reconciliationScheduler =
                new PaymentFulfillmentReconciliationScheduler(paymentOrderRepository, paymentFulfillmentService);

        PaymentOrder paidUnfulfilled = PaymentOrder.builder()
                .orderId(UUID.randomUUID())
                .orderCode(2026111288L)
                .status(PaymentOrderStatus.PAID)
                .build();

        when(paymentOrderRepository.findOrdersNeedingFulfillmentRetry(
                eq(PaymentOrderStatus.PAID), any(), any(), any(LocalDateTime.class), anyInt(), any()))
                .thenReturn(List.of(paidUnfulfilled));

        reconciliationScheduler.retryUnfulfilledPaidOrders();

        verify(paymentFulfillmentService).fulfillPaidOrder(2026111288L);
    }
}
