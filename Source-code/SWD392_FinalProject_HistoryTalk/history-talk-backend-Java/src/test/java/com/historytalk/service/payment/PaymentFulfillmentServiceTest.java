package com.historytalk.service.payment;

import com.historytalk.entity.enums.PaymentFulfillmentStatus;
import com.historytalk.entity.enums.PaymentOrderStatus;
import com.historytalk.entity.enums.SubscriptionEndReason;
import com.historytalk.entity.enums.UserRole;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentFulfillmentServiceTest {

    @Mock
    private PaymentOrderRepository paymentOrderRepository;

    @Mock
    private UserTierRepository userTierRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private SchoolRepository schoolRepository;

    @InjectMocks
    private PaymentFulfillmentService paymentFulfillmentService;

    @Test
    void fulfillPaidOrderCreatesSubscriptionAndResetsTokens() {
        UUID userId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        User user = User.builder()
                .uid(userId)
                .userName("customer")
                .email("customer@example.com")
                .role(UserRole.CUSTOMER)
                .token(0)
                .build();
        Tier tier = Tier.builder()
                .tierId(UUID.randomUUID())
                .title("plus")
                .level(1)
                .dailyToken(100)
                .build();
        PaymentOrder order = PaymentOrder.builder()
                .orderId(orderId)
                .orderCode(123456789L)
                .user(user)
                .tier(tier)
                .plan(planOf(tier, 49_000, 1))
                .amount(49_000)
                .status(PaymentOrderStatus.PAID)
                .fulfillmentStatus(PaymentFulfillmentStatus.PENDING)
                .build();

        when(paymentOrderRepository.findByOrderCodeForUpdate(order.getOrderCode())).thenReturn(Optional.of(order));
        when(paymentOrderRepository.save(any(PaymentOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(userTierRepository.findByPaymentOrder_OrderId(orderId)).thenReturn(Optional.empty());
        when(userTierRepository.save(any(UserTier.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        boolean fulfilled = paymentFulfillmentService.fulfillPaidOrder(order.getOrderCode());

        assertThat(fulfilled).isTrue();
        assertThat(order.getFulfillmentStatus()).isEqualTo(PaymentFulfillmentStatus.FULFILLED);
        assertThat(order.getFulfilledAt()).isNotNull();
        assertThat(order.getFulfillmentAttempts()).isEqualTo(1);
        assertThat(user.getToken()).isEqualTo(100);
        assertThat(user.getLastTokenResetAt()).isNotNull();

        ArgumentCaptor<UserTier> userTierCaptor = ArgumentCaptor.forClass(UserTier.class);
        verify(userTierRepository).save(userTierCaptor.capture());
        assertThat(userTierCaptor.getValue().getPaymentOrder()).isSameAs(order);
        assertThat(userTierCaptor.getValue().getUser()).isSameAs(user);
        assertThat(userTierCaptor.getValue().getTier()).isSameAs(tier);
    }

    @Test
    void fulfillPaidOrderSkipsAlreadyFulfilledOrder() {
        PaymentOrder order = PaymentOrder.builder()
                .orderId(UUID.randomUUID())
                .orderCode(987654321L)
                .status(PaymentOrderStatus.PAID)
                .fulfillmentStatus(PaymentFulfillmentStatus.FULFILLED)
                .fulfilledAt(LocalDateTime.now(ZoneOffset.UTC))
                .build();

        when(paymentOrderRepository.findByOrderCodeForUpdate(order.getOrderCode())).thenReturn(Optional.of(order));

        boolean fulfilled = paymentFulfillmentService.fulfillPaidOrder(order.getOrderCode());

        assertThat(fulfilled).isTrue();
        verify(userTierRepository, never()).save(any(UserTier.class));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void fulfillPaidOrderSucceedsWhenUserAlreadyHasActiveSubscription() {
        UUID userId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        User user = User.builder()
                .uid(userId)
                .userName("customer")
                .email("customer@example.com")
                .role(UserRole.CUSTOMER)
                .token(1500)
                .build();
        Tier tier = Tier.builder()
                .tierId(UUID.randomUUID())
                .title("plus")
                .level(1)
                .dailyToken(5000)
                .build();
        PaymentOrder order = PaymentOrder.builder()
                .orderId(orderId)
                .orderCode(111222333L)
                .user(user)
                .tier(tier)
                .plan(planOf(tier, 49_000, 1))
                .amount(49_000)
                .status(PaymentOrderStatus.PAID)
                .fulfillmentStatus(PaymentFulfillmentStatus.PENDING)
                .build();

        when(paymentOrderRepository.findByOrderCodeForUpdate(order.getOrderCode())).thenReturn(Optional.of(order));
        when(paymentOrderRepository.save(any(PaymentOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(userTierRepository.findByPaymentOrder_OrderId(orderId)).thenReturn(Optional.empty());
        when(userTierRepository.save(any(UserTier.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        boolean fulfilled = paymentFulfillmentService.fulfillPaidOrder(order.getOrderCode());

        assertThat(fulfilled).isTrue();
        assertThat(order.getFulfillmentStatus()).isEqualTo(PaymentFulfillmentStatus.FULFILLED);
        assertThat(user.getToken()).isEqualTo(6500);
        verify(userTierRepository).save(any(UserTier.class));
        verify(userRepository).save(any(User.class));
    }

    @Test
    void fulfillPaidOrderMarksFailedWhenOrderUserIsMissing() {
        UUID orderId = UUID.randomUUID();
        Tier tier = Tier.builder()
                .tierId(UUID.randomUUID())
                .title("plus")
                .level(1)
                .dailyToken(5000)
                .build();
        PaymentOrder order = PaymentOrder.builder()
                .orderId(orderId)
                .orderCode(111222334L)
                .user(null)
                .tier(tier)
                .plan(planOf(tier, 49_000, 1))
                .amount(49_000)
                .status(PaymentOrderStatus.PAID)
                .fulfillmentStatus(PaymentFulfillmentStatus.PENDING)
                .build();

        when(paymentOrderRepository.findByOrderCodeForUpdate(order.getOrderCode())).thenReturn(Optional.of(order));
        when(paymentOrderRepository.save(any(PaymentOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(userTierRepository.findByPaymentOrder_OrderId(orderId)).thenReturn(Optional.empty());

        boolean fulfilled = paymentFulfillmentService.fulfillPaidOrder(order.getOrderCode());

        assertThat(fulfilled).isFalse();
        assertThat(order.getFulfillmentStatus()).isEqualTo(PaymentFulfillmentStatus.FAILED);
        assertThat(order.getFulfillmentError()).contains("Người dùng của đơn hàng không tồn tại hoặc đã bị xóa");
        verify(userTierRepository, never()).save(any(UserTier.class));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void fulfillPaidOrder_SchoolTokenTopup_Success() {
        UUID orderId = UUID.randomUUID();
        UUID schoolId = UUID.randomUUID();

        School school = School.builder()
                .id(schoolId)
                .name("THPT Chuyên Lê Hồng Phong")
                .schoolCode("LHP-HCM")
                .totalSchoolTokenQuota(100_000_000)
                .unallocatedTokenQuota(50_000)
                .build();

        PaymentOrder order = PaymentOrder.builder()
                .orderId(orderId)
                .orderCode(998877665L)
                .school(school)
                .orderType(PaymentOrderType.SCHOOL_TOKEN_TOPUP)
                .topupTokens(10_000_000L)
                .amount(1_500_000)
                .status(PaymentOrderStatus.PAID)
                .fulfillmentStatus(PaymentFulfillmentStatus.PENDING)
                .build();

        when(paymentOrderRepository.findByOrderCodeForUpdate(order.getOrderCode())).thenReturn(Optional.of(order));
        when(paymentOrderRepository.save(any(PaymentOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(schoolRepository.save(any(School.class))).thenAnswer(invocation -> invocation.getArgument(0));

        boolean fulfilled = paymentFulfillmentService.fulfillPaidOrder(order.getOrderCode());

        assertThat(fulfilled).isTrue();
        assertThat(order.getFulfillmentStatus()).isEqualTo(PaymentFulfillmentStatus.FULFILLED);
        assertThat(school.getTotalSchoolTokenQuota()).isEqualTo(110_000_000);
        assertThat(school.getUnallocatedTokenQuota()).isEqualTo(10_050_000);
        verify(schoolRepository).save(school);
        verify(paymentOrderRepository, atLeastOnce()).save(order);
    }

    @Test
    void newPurchaseStartsNowForPlanMonthsAndGrantsDailyToken() {
        User user = customer(0);
        Tier pro = tierOf("pro", 2, 10_000);
        PaymentOrder order = paidOrder(user, planOf(pro, 99_000, 12), 500000001L);
        stubFulfillment(order);

        LocalDateTime before = LocalDateTime.now(ZoneOffset.UTC);
        assertThat(paymentFulfillmentService.fulfillPaidOrder(order.getOrderCode())).isTrue();
        LocalDateTime after = LocalDateTime.now(ZoneOffset.UTC);

        ArgumentCaptor<UserTier> created = ArgumentCaptor.forClass(UserTier.class);
        verify(userTierRepository).save(created.capture());
        UserTier row = created.getValue();
        assertThat(row.getStartTime()).isBetween(before, after);
        assertThat(row.getEndTime()).isEqualTo(row.getStartTime().plusMonths(12));
        assertThat(row.getIsActive()).isTrue();
        assertThat(row.getPlan()).isSameAs(order.getPlan());
        assertThat(user.getToken()).isEqualTo(10_000);
        assertThat(user.getLastTokenResetAt()).isEqualTo(row.getStartTime());
    }

    @Test
    void newRowStoresPurchaseTimeDailyToken() {
        User user = customer(0);
        Tier pro = tierOf("pro", 2, 10_000);
        PaymentOrder order = paidOrder(user, planOf(pro, 99_000, 12), 500000011L);
        stubFulfillment(order);

        assertThat(paymentFulfillmentService.fulfillPaidOrder(order.getOrderCode())).isTrue();

        ArgumentCaptor<UserTier> created = ArgumentCaptor.forClass(UserTier.class);
        verify(userTierRepository).save(created.capture());
        assertThat(created.getValue().getDailyToken()).isEqualTo(10_000);
    }

    @Test
    void bonusDaysExtendEndTime() {
        User user = customer(0);
        Tier pro = tierOf("pro", 2, 10_000);
        PaymentOrder order = paidOrder(user, planOf(pro, 99_000, 12), 500000012L);
        order.setBonusDays(31);
        stubFulfillment(order);

        assertThat(paymentFulfillmentService.fulfillPaidOrder(order.getOrderCode())).isTrue();

        ArgumentCaptor<UserTier> created = ArgumentCaptor.forClass(UserTier.class);
        verify(userTierRepository).save(created.capture());
        UserTier row = created.getValue();
        assertThat(row.getEndTime()).isEqualTo(row.getStartTime().plusMonths(12).plusDays(31));
    }

    @Test
    void renewalQueuesAfterLastChainRowAndGrantsNothing() {
        User user = customer(777);
        LocalDateTime lastReset = LocalDateTime.now(ZoneOffset.UTC).minusHours(3);
        user.setLastTokenResetAt(lastReset);
        Tier plus = tierOf("plus", 1, 5_000);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        UserTier running = chainRow(user, plus, now.minusDays(15), now.plusDays(15));
        UserTier queued = chainRow(user, plus, now.plusDays(15), now.plusDays(45));
        PaymentOrder order = paidOrder(user, planOf(plus, 49_000, 1), 500000002L);
        stubFulfillment(order);
        when(userTierRepository.findPaidChainByUid(eq(user.getUid()), any())).thenReturn(List.of(running, queued));

        assertThat(paymentFulfillmentService.fulfillPaidOrder(order.getOrderCode())).isTrue();

        ArgumentCaptor<UserTier> created = ArgumentCaptor.forClass(UserTier.class);
        verify(userTierRepository).save(created.capture());
        UserTier row = created.getValue();
        assertThat(row.getStartTime()).isEqualTo(queued.getEndTime());
        assertThat(row.getEndTime()).isEqualTo(queued.getEndTime().plusMonths(1));
        assertThat(running.getIsActive()).isTrue();
        assertThat(queued.getIsActive()).isTrue();
        assertThat(running.getReplacedBy()).isNull();
        assertThat(user.getToken()).isEqualTo(777);
        assertThat(user.getLastTokenResetAt()).isEqualTo(lastReset);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void upgradeReplacesWholeChainKeepingPlannedEnd() {
        User user = customer(3_000);
        Tier plus = tierOf("plus", 1, 5_000);
        Tier pro = tierOf("pro", 2, 10_000);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime runningEnd = now.plusDays(15);
        LocalDateTime queuedEnd = now.plusDays(45);
        UserTier running = chainRow(user, plus, now.minusDays(15), runningEnd);
        UserTier queued = chainRow(user, plus, runningEnd, queuedEnd);
        PaymentOrder order = paidOrder(user, planOf(pro, 99_000, 1), 500000003L);
        stubFulfillment(order);
        when(userTierRepository.findPaidChainByUid(eq(user.getUid()), any())).thenReturn(List.of(running, queued));

        assertThat(paymentFulfillmentService.fulfillPaidOrder(order.getOrderCode())).isTrue();

        ArgumentCaptor<UserTier> created = ArgumentCaptor.forClass(UserTier.class);
        verify(userTierRepository, times(3)).save(created.capture());
        UserTier row = created.getAllValues().get(0);
        assertThat(row.getTier()).isSameAs(pro);
        assertThat(row.getEndTime()).isEqualTo(row.getStartTime().plusMonths(1));
        for (UserTier old : List.of(running, queued)) {
            assertThat(old.getIsActive()).isFalse();
            assertThat(old.getEndedReason()).isEqualTo(SubscriptionEndReason.REPLACED);
            assertThat(old.getEndedAt()).isEqualTo(row.getStartTime());
            assertThat(old.getReplacedBy()).isSameAs(row);
        }
        assertThat(running.getEndTime()).isEqualTo(runningEnd);
        assertThat(queued.getEndTime()).isEqualTo(queuedEnd);
        assertThat(user.getToken()).isEqualTo(13_000);
    }

    @Test
    void missingPlanFailsFulfillment() {
        User user = customer(0);
        PaymentOrder order = paidOrder(user, null, 500000004L);
        stubFulfillment(order);

        assertThat(paymentFulfillmentService.fulfillPaidOrder(order.getOrderCode())).isFalse();
        assertThat(order.getFulfillmentError()).contains("Gói hội viên của đơn hàng không tồn tại hoặc đã bị xóa");
        verify(userTierRepository, never()).save(any(UserTier.class));
    }

    @Test
    void softDeletedPlanStillFulfillsPaidOrder() {
        User user = customer(0);
        Tier tier = tierOf("plus", 1, 100);
        TierPlan plan = planOf(tier, 49_000, 1);
        plan.setDeletedAt(LocalDateTime.now(ZoneOffset.UTC));
        PaymentOrder order = paidOrder(user, plan, 500000005L);
        stubFulfillment(order);

        assertThat(paymentFulfillmentService.fulfillPaidOrder(order.getOrderCode())).isTrue();
        assertThat(order.getFulfillmentStatus()).isEqualTo(PaymentFulfillmentStatus.FULFILLED);
        verify(userTierRepository).save(any(UserTier.class));
    }

    private void stubFulfillment(PaymentOrder order) {
        when(paymentOrderRepository.findByOrderCodeForUpdate(order.getOrderCode())).thenReturn(Optional.of(order));
        when(paymentOrderRepository.save(any(PaymentOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(userTierRepository.findByPaymentOrder_OrderId(order.getOrderId())).thenReturn(Optional.empty());
        lenient().when(userTierRepository.save(any(UserTier.class))).thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static User customer(int token) {
        return User.builder().uid(UUID.randomUUID()).userName("customer").email("c@example.com")
                .role(UserRole.CUSTOMER).token(token).build();
    }

    private static Tier tierOf(String title, int level, int dailyToken) {
        return Tier.builder().tierId(UUID.randomUUID()).title(title).level(level).dailyToken(dailyToken).build();
    }

    private static UserTier chainRow(User user, Tier tier, LocalDateTime start, LocalDateTime end) {
        return UserTier.builder().id(UUID.randomUUID()).user(user).tier(tier)
                .startTime(start).endTime(end).isActive(true).build();
    }

    private static TierPlan planOf(Tier tier, int price, int months) {
        return TierPlan.builder().planId(UUID.randomUUID()).tier(tier).price(price).durationMonths(months).build();
    }

    private static PaymentOrder paidOrder(User user, TierPlan plan, long orderCode) {
        return PaymentOrder.builder()
                .orderId(UUID.randomUUID())
                .orderCode(orderCode)
                .user(user)
                .tier(plan == null ? null : plan.getTier())
                .plan(plan)
                .amount(plan == null ? 0 : plan.getPrice())
                .status(PaymentOrderStatus.PAID)
                .fulfillmentStatus(PaymentFulfillmentStatus.PENDING)
                .build();
    }
}
