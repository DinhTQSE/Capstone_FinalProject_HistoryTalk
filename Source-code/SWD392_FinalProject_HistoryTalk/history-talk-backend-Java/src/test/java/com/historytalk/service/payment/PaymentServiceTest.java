package com.historytalk.service.payment;

import com.historytalk.config.PayOSConfig;
import com.historytalk.dto.payment.AdminPaymentHistoryResponse;
import com.historytalk.dto.payment.CreatePaymentResponse;
import com.historytalk.dto.payment.PayOSReturnRequest;
import com.historytalk.dto.payment.PayOSReturnResponse;
import com.historytalk.dto.payment.PaymentHistoryResponse;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.payment.TierResponse;
import com.historytalk.dto.school.CreateSchoolTokenPurchaseRequest;
import com.historytalk.dto.school.SchoolTokenPurchaseHistoryResponse;
import com.historytalk.dto.school.SchoolTokenPurchaseResponse;
import com.historytalk.entity.enums.PaymentOrderType;
import com.historytalk.entity.enums.SubscriptionEndReason;
import com.historytalk.dto.payment.SubscriptionResponse;
import com.historytalk.entity.school.School;
import com.historytalk.security.AuthenticatedPrincipal;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import com.historytalk.entity.enums.PaymentOrderStatus;
import com.historytalk.entity.enums.UserRole;
import com.historytalk.entity.payment.PaymentOrder;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.TierPlan;
import com.historytalk.entity.payment.UserTier;
import com.historytalk.entity.user.User;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.payment.PaymentOrderRepository;
import com.historytalk.repository.payment.TierPlanRepository;
import com.historytalk.repository.payment.UserTierRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import vn.payos.PayOS;
import vn.payos.model.v2.paymentRequests.CreatePaymentLinkRequest;
import vn.payos.model.v2.paymentRequests.CreatePaymentLinkResponse;
import vn.payos.model.v2.paymentRequests.PaymentLink;
import vn.payos.model.v2.paymentRequests.PaymentLinkStatus;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private PayOS payOS;

    @Mock
    private PayOSConfig payOSConfig;

    @Mock
    private UserRepository userRepository;

    @Mock
    private TierPlanRepository tierPlanRepository;

    @Mock
    private PaymentOrderRepository paymentOrderRepository;

    @Mock
    private UserTierRepository userTierRepository;

    @Spy
    private TierUpgradeCalculator tierUpgradeCalculator = new TierUpgradeCalculator();

    @InjectMocks
    private PaymentService paymentService;

    private UUID userId;
    private UUID tierId;
    private User customer;
    private Tier plusTier;
    private TierPlan plusPlan;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        tierId = UUID.randomUUID();

        customer = User.builder()
                .uid(userId)
                .userName("customer_01")
                .email("customer01@example.com")
                .role(UserRole.CUSTOMER)
                .token(100)
                .build();

        plusTier = Tier.builder()
                .tierId(UUID.randomUUID())
                .code("PLUS")
                .title("Plus Monthly")
                .level(1)
                .dailyToken(50_000)
                .isActive(true)
                .build();
        plusPlan = TierPlan.builder()
                .planId(tierId)
                .tier(plusTier)
                .durationMonths(1)
                .price(49_000)
                .isActive(true)
                .build();
    }

    @Test
    @DisplayName("WF-05 / DS-05a: Customer creates PayOS checkout for paid tier and receives checkoutUrl + qrCode")
    void createPayOSCheckout_ValidPaidTier_CreatesPendingOrderAndReturnsCheckoutUrl() throws Exception {
        CreatePaymentLinkResponse linkResponse = mock(CreatePaymentLinkResponse.class);
        when(linkResponse.getPaymentLinkId()).thenReturn("plink_123456");
        when(linkResponse.getCheckoutUrl()).thenReturn("https://pay.payos.vn/web/plink_123456");
        when(linkResponse.getQrCode()).thenReturn("00020101021238570010A00000072701270006970422");

        when(userRepository.findById(userId)).thenReturn(Optional.of(customer));
        when(tierPlanRepository.findById(tierId)).thenReturn(Optional.of(plusPlan));
        when(userTierRepository.findPaidChainByUid(eq(userId), any(LocalDateTime.class)))
                .thenReturn(List.of());
        when(payOSConfig.getReturnUrl()).thenReturn("https://historytalk.vn/payment/return");
        when(payOSConfig.getCancelUrl()).thenReturn("https://historytalk.vn/payment/cancel");
        when(payOS.paymentRequests().create(any(CreatePaymentLinkRequest.class))).thenReturn(linkResponse);
        when(paymentOrderRepository.save(any(PaymentOrder.class))).thenAnswer(inv -> {
            PaymentOrder o = inv.getArgument(0);
            if (o.getOrderId() == null) {
                o.setOrderId(UUID.randomUUID());
            }
            return o;
        });

        CreatePaymentResponse response = paymentService.createPayOSCheckout(userId, tierId.toString());

        assertThat(response.getStatus()).isEqualTo("PENDING");
        assertThat(response.getAmount()).isEqualTo(49_000);
        assertThat(response.getCheckoutUrl()).isEqualTo("https://pay.payos.vn/web/plink_123456");
        assertThat(response.getPaymentLinkId()).isEqualTo("plink_123456");
        assertThat(response.getExpiredAt()).endsWith("Z");
        verify(paymentOrderRepository).saveAndFlush(any(PaymentOrder.class));
        verify(paymentOrderRepository).save(any(PaymentOrder.class));
    }

    @Test
    @DisplayName("WF-05 / DS-05b (MSG30): Customer with active paid subscription is blocked from buying a tier without more features while the paid chain is running")
    void createPayOSCheckout_ActivePaidSubscriptionExists_ThrowsInvalidRequestException() {
        UserTier activePaid = UserTier.builder()
                .user(customer)
                .tier(Tier.builder().tierId(UUID.randomUUID()).code("PRO").title("Pro").level(2).dailyToken(100_000).isActive(true).build())
                .endTime(LocalDateTime.now(ZoneOffset.UTC).plusDays(20))
                .build();

        when(userRepository.findById(userId)).thenReturn(Optional.of(customer));
        when(tierPlanRepository.findById(tierId)).thenReturn(Optional.of(plusPlan));
        when(userTierRepository.findPaidChainByUid(eq(userId), any(LocalDateTime.class)))
                .thenReturn(List.of(activePaid));

        assertThatThrownBy(() -> paymentService.createPayOSCheckout(userId, tierId.toString()))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("nhiều tính năng hơn");

        verify(paymentOrderRepository, never()).save(any());
    }

    @Test
    @DisplayName("WF-05: Free tier (amount <= 0) is rejected for PayOS checkout")
    void createPayOSCheckout_FreeTier_ThrowsInvalidRequestException() {
        plusTier.setLevel(0);
        when(userRepository.findById(userId)).thenReturn(Optional.of(customer));
        when(tierPlanRepository.findById(tierId)).thenReturn(Optional.of(plusPlan));

        assertThatThrownBy(() -> paymentService.createPayOSCheckout(userId, tierId.toString()))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Gói miễn phí không cần thanh toán");
    }

    // ── P2: at most one open tier checkout per user ─────────────────────────────

    private static final long OLD_CODE = 111L;
    private static final String CANCEL_REASON = "Thay bằng phiên thanh toán mới";

    /** Stubs a valid full-price Plus checkout; returns nothing about the old order. */
    private void stubValidCheckout() throws Exception {
        CreatePaymentLinkResponse linkResponse = mock(CreatePaymentLinkResponse.class);
        lenient().when(linkResponse.getPaymentLinkId()).thenReturn("plink_new");
        lenient().when(linkResponse.getCheckoutUrl()).thenReturn("https://pay.payos.vn/web/plink_new");
        when(userRepository.findById(userId)).thenReturn(Optional.of(customer));
        when(tierPlanRepository.findById(tierId)).thenReturn(Optional.of(plusPlan));
        when(userTierRepository.findPaidChainByUid(eq(userId), any(LocalDateTime.class)))
                .thenReturn(List.of());
        lenient().when(payOSConfig.getReturnUrl()).thenReturn("https://historytalk.vn/payment/return");
        lenient().when(payOSConfig.getCancelUrl()).thenReturn("https://historytalk.vn/payment/cancel");
        lenient().when(payOS.paymentRequests().create(any(CreatePaymentLinkRequest.class))).thenReturn(linkResponse);
        lenient().when(paymentOrderRepository.save(any(PaymentOrder.class))).thenAnswer(inv -> {
            PaymentOrder o = inv.getArgument(0);
            if (o.getOrderId() == null) {
                o.setOrderId(UUID.randomUUID());
            }
            return o;
        });
    }

    private PaymentOrder stubOpenOrder(LocalDateTime expiredAt, PaymentOrderStatus statusUnderLock) {
        PaymentOrder old = PaymentOrder.builder()
                .orderId(UUID.randomUUID())
                .user(customer)
                .tier(plusTier)
                .orderCode(OLD_CODE)
                .amount(49_000)
                .status(statusUnderLock)
                .expiredAt(expiredAt)
                .build();
        when(paymentOrderRepository.findOrderCodesByUserAndStatusAndType(
                userId, PaymentOrderStatus.PENDING, PaymentOrderType.TIER_SUBSCRIPTION)).thenReturn(List.of(OLD_CODE));
        when(paymentOrderRepository.findByOrderCodeForUpdate(OLD_CODE)).thenReturn(Optional.of(old));
        return old;
    }

    @Test
    void createPayOSCheckout_openOrderExists_cancelsItAtPayOSThenCreatesNew() throws Exception {
        stubValidCheckout();
        PaymentOrder old = stubOpenOrder(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(10), PaymentOrderStatus.PENDING);

        CreatePaymentResponse response = paymentService.createPayOSCheckout(userId, tierId.toString());

        verify(payOS.paymentRequests()).cancel(OLD_CODE, CANCEL_REASON);
        assertThat(old.getStatus()).isEqualTo(PaymentOrderStatus.CANCELLED);
        InOrder flushOrder = inOrder(paymentOrderRepository);
        flushOrder.verify(paymentOrderRepository).saveAndFlush(old);
        flushOrder.verify(paymentOrderRepository).saveAndFlush(argThat(o -> o != old));
        assertThat(response.getStatus()).isEqualTo("PENDING");
    }

    @Test
    void createPayOSCheckout_openOrderPastExpiry_marksExpiredWithoutPayOSCall() throws Exception {
        stubValidCheckout();
        PaymentOrder old = stubOpenOrder(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1), PaymentOrderStatus.PENDING);

        paymentService.createPayOSCheckout(userId, tierId.toString());

        assertThat(old.getStatus()).isEqualTo(PaymentOrderStatus.EXPIRED);
        verify(payOS.paymentRequests(), never()).cancel(anyLong(), anyString());
        verify(paymentOrderRepository).saveAndFlush(old);
        verify(paymentOrderRepository).saveAndFlush(argThat(o -> o != old));
    }

    @Test
    void createPayOSCheckout_openOrderAlreadyClosedMeanwhile_isSkipped() throws Exception {
        stubValidCheckout();
        PaymentOrder old = stubOpenOrder(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(10), PaymentOrderStatus.PAID);

        paymentService.createPayOSCheckout(userId, tierId.toString());

        assertThat(old.getStatus()).isEqualTo(PaymentOrderStatus.PAID);
        verify(payOS.paymentRequests(), never()).cancel(anyLong(), anyString());
        verify(paymentOrderRepository, never()).saveAndFlush(old);
        verify(paymentOrderRepository).saveAndFlush(any(PaymentOrder.class));
    }

    @Test
    void createPayOSCheckout_cancelRefused_linkAlreadyCancelled_marksCancelledAndProceeds() throws Exception {
        stubValidCheckout();
        PaymentOrder old = stubOpenOrder(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(10), PaymentOrderStatus.PENDING);
        when(payOS.paymentRequests().cancel(OLD_CODE, CANCEL_REASON)).thenThrow(new RuntimeException("link not pending"));
        PaymentLink link = mock(PaymentLink.class);
        when(link.getStatus()).thenReturn(PaymentLinkStatus.CANCELLED);
        when(payOS.paymentRequests().get(OLD_CODE)).thenReturn(link);

        paymentService.createPayOSCheckout(userId, tierId.toString());

        verify(paymentOrderRepository).saveAndFlush(old);
        verify(paymentOrderRepository).saveAndFlush(argThat(o -> o != old));
        assertThat(old.getStatus()).isEqualTo(PaymentOrderStatus.CANCELLED);
    }

    @Test
    void createPayOSCheckout_cancelRefused_linkPaid_throwsConflictAndCreatesNothing() {
        assertThatCode(this::stubValidCheckout).doesNotThrowAnyException();
        PaymentOrder old = stubOpenOrder(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(10), PaymentOrderStatus.PENDING);
        when(payOS.paymentRequests().cancel(OLD_CODE, CANCEL_REASON)).thenThrow(new RuntimeException("already paid"));
        PaymentLink link = mock(PaymentLink.class);
        when(link.getStatus()).thenReturn(PaymentLinkStatus.PAID);
        when(payOS.paymentRequests().get(OLD_CODE)).thenReturn(link);

        assertThatThrownBy(() -> paymentService.createPayOSCheckout(userId, tierId.toString()))
                .isInstanceOf(DataConflictException.class)
                .hasMessage("Phiên thanh toán trước của bạn đang được xử lý. Vui lòng thử lại sau ít phút.");

        assertThat(old.getStatus()).isEqualTo(PaymentOrderStatus.PENDING);
        verify(paymentOrderRepository, never()).saveAndFlush(any());
        verify(payOS.paymentRequests(), never()).create(any(CreatePaymentLinkRequest.class));
    }

    @Test
    void createPayOSCheckout_uniqueIndexHit_throwsConflictWithoutPayOSLink() throws Exception {
        stubValidCheckout();
        when(paymentOrderRepository.saveAndFlush(any(PaymentOrder.class)))
                .thenThrow(new DataIntegrityViolationException("ux_payment_order_one_pending_tier"));

        assertThatThrownBy(() -> paymentService.createPayOSCheckout(userId, tierId.toString()))
                .isInstanceOf(DataConflictException.class)
                .hasMessage("Bạn đang có một phiên thanh toán khác đang mở. Vui lòng thử lại.");

        verify(payOS.paymentRequests(), never()).create(any(CreatePaymentLinkRequest.class));
    }

    @Test
    void createPayOSCheckout_downgradeRejected_doesNotTouchOpenOrder() {
        UserTier activePaid = UserTier.builder()
                .user(customer)
                .tier(Tier.builder().tierId(UUID.randomUUID()).code("PRO").title("Pro").level(2).dailyToken(100_000).isActive(true).build())
                .endTime(LocalDateTime.now(ZoneOffset.UTC).plusDays(20))
                .build();
        when(userRepository.findById(userId)).thenReturn(Optional.of(customer));
        when(tierPlanRepository.findById(tierId)).thenReturn(Optional.of(plusPlan));
        when(userTierRepository.findPaidChainByUid(eq(userId), any(LocalDateTime.class)))
                .thenReturn(List.of(activePaid));

        assertThatThrownBy(() -> paymentService.createPayOSCheckout(userId, tierId.toString()))
                .isInstanceOf(InvalidRequestException.class);

        verify(paymentOrderRepository, never()).findOrderCodesByUserAndStatusAndType(any(), any(), any());
    }

    @Test
    @DisplayName("WF-05 / DS-05b: User-initiated cancel on PayOS return marks order CANCELLED without upgrading tier")
    void handlePayOSReturn_UserCancelled_MarksOrderCancelled() {
        PaymentOrder order = PaymentOrder.builder()
                .orderId(UUID.randomUUID())
                .orderCode(2026111201L)
                .user(customer)
                .tier(plusTier)
                .status(PaymentOrderStatus.PENDING)
                .build();

        PayOSReturnRequest returnReq = PayOSReturnRequest.builder()
                .orderCode(2026111201L)
                .cancel(true)
                .status("CANCELLED")
                .build();

        when(paymentOrderRepository.findByOrderCode(2026111201L)).thenReturn(Optional.of(order));

        PayOSReturnResponse response = paymentService.handlePayOSReturn(userId, returnReq);

        assertThat(order.getStatus()).isEqualTo(PaymentOrderStatus.CANCELLED);
        assertThat(response.getResolvedStatus()).isEqualTo("CANCELLED");
        verify(paymentOrderRepository).save(order);
    }

    @Test
    @DisplayName("WF-05: Frontend PayOS return reporting PAID keeps order PENDING until verified HMAC webhook arrives")
    void handlePayOSReturn_FrontendReportsPaid_RemainsPendingWaitingForVerifiedWebhook() {
        PaymentOrder order = PaymentOrder.builder()
                .orderId(UUID.randomUUID())
                .orderCode(2026111202L)
                .user(customer)
                .tier(plusTier)
                .status(PaymentOrderStatus.PENDING)
                .build();

        PayOSReturnRequest returnReq = PayOSReturnRequest.builder()
                .orderCode(2026111202L)
                .cancel(false)
                .status("PAID")
                .build();

        when(paymentOrderRepository.findByOrderCode(2026111202L)).thenReturn(Optional.of(order));

        PayOSReturnResponse response = paymentService.handlePayOSReturn(userId, returnReq);

        assertThat(order.getStatus()).isEqualTo(PaymentOrderStatus.PENDING);
        assertThat(response.getResolvedStatus()).isEqualTo("PENDING");
        assertThat(response.getMessage()).contains("Thanh toán đang được xác minh");
        verify(paymentOrderRepository, never()).save(any());
    }

    @Test
    @DisplayName("WF-05: listActiveTiers returns active non-deleted subscription tiers")
    void listActiveTiers_ReturnsActiveNonDeletedTiers() {
        when(tierPlanRepository.findPurchasable()).thenReturn(List.of(plusPlan));

        List<TierResponse> tiers = paymentService.listActiveTiers();

        assertThat(tiers).hasSize(1);
        assertThat(tiers.get(0).getTitle()).isEqualTo("Plus Monthly");
        assertThat(tiers.get(0).getAmount()).isEqualTo(49_000);
    }

    @Test
    void compatTierListMapsPlansToOldShape() {
        Tier pro = Tier.builder().tierId(UUID.randomUUID()).code("PRO").title("Pro").level(2)
                .dailyToken(10_000).isActive(true).build();
        TierPlan pro12 = planOf(pro, 12, 999_000);
        when(tierPlanRepository.findPurchasable()).thenReturn(List.of(pro12));

        List<TierResponse> tiers = paymentService.listActiveTiers();

        assertThat(tiers).hasSize(1);
        assertThat(tiers.get(0).getTierId()).isEqualTo(pro12.getPlanId().toString());
        assertThat(tiers.get(0).getTitle()).isEqualTo("Pro");
        assertThat(tiers.get(0).getAmount()).isEqualTo(999_000);
        assertThat(tiers.get(0).getNoMonth()).isEqualTo(12);
        assertThat(tiers.get(0).getLimitedToken()).isEqualTo(10_000);
    }

    @Test
    void planCatalogGroupsPlansUnderTiers() {
        Tier pro = Tier.builder().tierId(UUID.randomUUID()).code("PRO").title("Pro").level(2)
                .dailyToken(10_000).isActive(true).build();
        when(tierPlanRepository.findPurchasable()).thenReturn(List.of(
                planOf(plusTier, 1, 49_000), planOf(plusTier, 12, 499_000),
                planOf(pro, 1, 99_000), planOf(pro, 12, 999_000)));

        List<com.historytalk.dto.gamification.TierResponse> catalog = paymentService.listPlanCatalog();

        assertThat(catalog).hasSize(2);
        assertThat(catalog.get(0).getCode()).isEqualTo("PLUS");
        assertThat(catalog.get(1).getCode()).isEqualTo("PRO");
        assertThat(catalog.get(0).getPlans()).extracting(p -> p.getDurationMonths()).containsExactly(1, 12);
        assertThat(catalog.get(1).getPlans()).extracting(p -> p.getDurationMonths()).containsExactly(1, 12);
        assertThat(catalog.get(1).getPlans().get(1).getPrice()).isEqualTo(999_000);
        assertThat(catalog.get(1).getPlans().get(1).getTierId()).isEqualTo(pro.getTierId());
    }

    @Test
    void planCatalogIncludesTierFeatures() {
        plusTier.setFeatures(new java.util.HashSet<>(List.of(
                com.historytalk.entity.enums.FeatureCode.MAP, com.historytalk.entity.enums.FeatureCode.VOICE,
                com.historytalk.entity.enums.FeatureCode.VIDEO, com.historytalk.entity.enums.FeatureCode.CHAT,
                com.historytalk.entity.enums.FeatureCode.QUIZ, com.historytalk.entity.enums.FeatureCode.VISUAL_NOVEL)));
        when(tierPlanRepository.findPurchasable()).thenReturn(List.of(planOf(plusTier, 1, 49_000)));

        List<com.historytalk.dto.gamification.TierResponse> catalog = paymentService.listPlanCatalog();

        assertThat(catalog.get(0).getFeatures())
                .containsExactly("VIDEO", "VISUAL_NOVEL", "CHAT", "VOICE", "QUIZ", "MAP");
    }

    private static TierPlan planOf(Tier tier, int months, int price) {
        return TierPlan.builder().planId(UUID.randomUUID()).tier(tier).durationMonths(months)
                .price(price).isActive(true).build();
    }

    @Test
    @DisplayName("WF-05: getMyPaymentHistory returns customer payment orders newest first")
    void getMyPaymentHistory_ReturnsCustomerOrdersNewestFirst() {
        PaymentOrder order = PaymentOrder.builder()
                .orderId(UUID.randomUUID())
                .orderCode(2026111203L)
                .user(customer)
                .tier(plusTier)
                .amount(49_000)
                .status(PaymentOrderStatus.PAID)
                .build();

        when(paymentOrderRepository.findByUser_UidOrderByCreatedAtDesc(userId)).thenReturn(List.of(order));

        List<PaymentHistoryResponse> history = paymentService.getMyPaymentHistory(userId);

        assertThat(history).hasSize(1);
        assertThat(history.get(0).getOrderCode()).isEqualTo(2026111203L);
        assertThat(history.get(0).getStatus()).isEqualTo("PAID");
    }

    @Test
    @DisplayName("createSchoolTokenPurchase - Success creates PayOS checkout and saves order")
    void createSchoolTokenPurchase_Success() throws Exception {
        UUID adminId = UUID.randomUUID();
        UUID schoolId = UUID.randomUUID();

        AuthenticatedPrincipal principal = new AuthenticatedPrincipal(
                "admin@school.edu.vn", adminId.toString(), "SCHOOL_ADMIN");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of(new SimpleGrantedAuthority("ROLE_SCHOOL_ADMIN"))));

        School school = School.builder()
                .id(schoolId)
                .name("Trường THPT Lê Quý Đôn")
                .schoolCode("LQD-HCM")
                .totalSchoolTokenQuota(100_000_000)
                .unallocatedTokenQuota(10_000)
                .build();

        User schoolAdmin = User.builder()
                .uid(adminId)
                .userName("lqd_admin")
                .school(school)
                .role(UserRole.SCHOOL_ADMIN)
                .build();

        when(userRepository.findById(adminId)).thenReturn(Optional.of(schoolAdmin));
        when(payOSConfig.getReturnUrl()).thenReturn("https://app.historytalk.vn/return");
        when(payOSConfig.getCancelUrl()).thenReturn("https://app.historytalk.vn/cancel");

        CreatePaymentLinkResponse linkResp = mock(CreatePaymentLinkResponse.class);
        when(linkResp.getPaymentLinkId()).thenReturn("plink_999");
        when(linkResp.getCheckoutUrl()).thenReturn("https://pay.payos.vn/web/999");
        when(linkResp.getQrCode()).thenReturn("000201010212...");
        when(payOS.paymentRequests().create(any(CreatePaymentLinkRequest.class))).thenReturn(linkResp);
        when(paymentOrderRepository.save(any(PaymentOrder.class))).thenAnswer(inv -> {
            PaymentOrder o = inv.getArgument(0);
            if (o.getOrderId() == null) {
                o.setOrderId(UUID.randomUUID());
            }
            return o;
        });

        CreateSchoolTokenPurchaseRequest req = CreateSchoolTokenPurchaseRequest.builder()
                .tokens(10_000_000L)
                .build();

        SchoolTokenPurchaseResponse resp = paymentService.createSchoolTokenPurchase(req);

        assertThat(resp).isNotNull();
        assertThat(resp.getTokens()).isEqualTo(10_000_000L);
        assertThat(resp.getAmount()).isEqualTo(1_500_000);
        assertThat(resp.getSchoolId()).isEqualTo(schoolId.toString());
        assertThat(resp.getSchoolName()).isEqualTo("Trường THPT Lê Quý Đôn");
        assertThat(resp.getCheckoutUrl()).isEqualTo("https://pay.payos.vn/web/999");
        assertThat(resp.getQrCode()).isEqualTo("000201010212...");
        verify(paymentOrderRepository, times(2)).save(any(PaymentOrder.class));

        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("createSchoolTokenPurchase - an abandoned open top-up is cancelled before the new checkout")
    void createSchoolTokenPurchase_openOrderExists_cancelsItFirst() throws Exception {
        UUID adminId = UUID.randomUUID();
        AuthenticatedPrincipal principal = new AuthenticatedPrincipal(
                "admin@school.edu.vn", adminId.toString(), "SCHOOL_ADMIN");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of(new SimpleGrantedAuthority("ROLE_SCHOOL_ADMIN"))));
        School school = School.builder().id(UUID.randomUUID()).name("Trường THPT Lê Quý Đôn").schoolCode("LQD-HCM").build();
        User schoolAdmin = User.builder().uid(adminId).userName("lqd_admin").school(school).role(UserRole.SCHOOL_ADMIN).build();
        when(userRepository.findById(adminId)).thenReturn(Optional.of(schoolAdmin));

        PaymentOrder old = PaymentOrder.builder()
                .orderId(UUID.randomUUID())
                .user(schoolAdmin)
                .school(school)
                .orderType(PaymentOrderType.SCHOOL_TOKEN_TOPUP)
                .orderCode(OLD_CODE)
                .amount(15_000)
                .status(PaymentOrderStatus.PENDING)
                .expiredAt(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(10))
                .build();
        when(paymentOrderRepository.findOrderCodesByUserAndStatusAndType(
                adminId, PaymentOrderStatus.PENDING, PaymentOrderType.SCHOOL_TOKEN_TOPUP)).thenReturn(List.of(OLD_CODE));
        when(paymentOrderRepository.findByOrderCodeForUpdate(OLD_CODE)).thenReturn(Optional.of(old));

        CreatePaymentLinkResponse linkResp = mock(CreatePaymentLinkResponse.class);
        when(payOSConfig.getReturnUrl()).thenReturn("https://app.historytalk.vn/return");
        when(payOSConfig.getCancelUrl()).thenReturn("https://app.historytalk.vn/cancel");
        when(linkResp.getCheckoutUrl()).thenReturn("https://pay.payos.vn/web/1000");
        when(payOS.paymentRequests().create(any(CreatePaymentLinkRequest.class))).thenReturn(linkResp);
        when(paymentOrderRepository.save(any(PaymentOrder.class))).thenAnswer(inv -> {
            PaymentOrder o = inv.getArgument(0);
            if (o.getOrderId() == null) {
                o.setOrderId(UUID.randomUUID());
            }
            return o;
        });

        SchoolTokenPurchaseResponse resp = paymentService.createSchoolTokenPurchase(
                CreateSchoolTokenPurchaseRequest.builder().tokens(100_000L).build());

        verify(payOS.paymentRequests()).cancel(OLD_CODE, CANCEL_REASON);
        assertThat(old.getStatus()).isEqualTo(PaymentOrderStatus.CANCELLED);
        verify(paymentOrderRepository).saveAndFlush(old);
        assertThat(resp.getOrderCode()).isNotEqualTo(OLD_CODE);
        assertThat(resp.getStatus()).isEqualTo("PENDING");

        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("getSchoolTokenPurchaseHistory - Success returns paginated purchases")
    void getSchoolTokenPurchaseHistory_Success() {
        UUID adminId = UUID.randomUUID();
        UUID schoolId = UUID.randomUUID();

        AuthenticatedPrincipal principal = new AuthenticatedPrincipal(
                "admin@school.edu.vn", adminId.toString(), "SCHOOL_ADMIN");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of(new SimpleGrantedAuthority("ROLE_SCHOOL_ADMIN"))));

        School school = School.builder()
                .id(schoolId)
                .name("Trường THPT Lê Quý Đôn")
                .schoolCode("LQD-HCM")
                .build();

        User schoolAdmin = User.builder()
                .uid(adminId)
                .userName("lqd_admin")
                .school(school)
                .role(UserRole.SCHOOL_ADMIN)
                .build();

        when(userRepository.findById(adminId)).thenReturn(Optional.of(schoolAdmin));

        PaymentOrder order = PaymentOrder.builder()
                .orderId(UUID.randomUUID())
                .orderCode(888777666L)
                .school(school)
                .orderType(PaymentOrderType.SCHOOL_TOKEN_TOPUP)
                .topupTokens(5_000_000L)
                .amount(750_000)
                .status(PaymentOrderStatus.PAID)
                .createdAt(LocalDateTime.of(2026, 11, 25, 10, 40, 0))
                .build();

        Page<PaymentOrder> page = new PageImpl<>(List.of(order), PageRequest.of(0, 10), 1);
        when(paymentOrderRepository.findBySchoolIdAndOrderTypeOrderByCreatedAtDesc(eq(schoolId), eq(PaymentOrderType.SCHOOL_TOKEN_TOPUP), any(Pageable.class)))
                .thenReturn(page);

        PaginatedResponse<SchoolTokenPurchaseHistoryResponse> history =
                paymentService.getSchoolTokenPurchaseHistory(PageRequest.of(0, 10));

        assertThat(history).isNotNull();
        assertThat(history.getContent()).hasSize(1);
        assertThat(history.getContent().get(0).getOrderCode()).isEqualTo(888777666L);
        assertThat(history.getContent().get(0).getTokens()).isEqualTo(5_000_000L);
        assertThat(history.getContent().get(0).getAmount()).isEqualTo(750_000);
        assertThat(history.getContent().get(0).getCreatedAt()).isEqualTo("2026-11-25T10:40:00Z");

        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("getAllPaymentHistory handles SCHOOL_TOKEN_TOPUP orders with null tier without NPE")
    void getAllPaymentHistory_NullTierSchoolTopup_DoesNotThrowNpeAndFormatsUtc() {
        School school = School.builder()
                .id(UUID.randomUUID())
                .name("THPT Demo WF1")
                .build();
        PaymentOrder topupOrder = PaymentOrder.builder()
                .orderId(UUID.randomUUID())
                .orderCode(1795603222636564L)
                .user(customer)
                .school(school)
                .tier(null)
                .orderType(PaymentOrderType.SCHOOL_TOKEN_TOPUP)
                .topupTokens(100_000L)
                .amount(15_000)
                .status(PaymentOrderStatus.PENDING)
                .createdAt(LocalDateTime.of(2026, 11, 25, 10, 40, 0))
                .build();

        Page<PaymentOrder> page = new PageImpl<>(List.of(topupOrder), PageRequest.of(0, 20), 1);
        when(paymentOrderRepository.findAllForAdmin(isNull(), isNull(), any(Pageable.class)))
                .thenReturn(page);

        PaginatedResponse<AdminPaymentHistoryResponse> result =
                paymentService.getAllPaymentHistory(null, null, PageRequest.of(0, 20));

        assertThat(result.getContent()).hasSize(1);
        AdminPaymentHistoryResponse item = result.getContent().get(0);
        assertThat(item.getTierId()).isNull();
        assertThat(item.getTierTitle()).isEqualTo("Nạp quỹ token trường — THPT Demo WF1");
        assertThat(item.getCreatedAt()).isEqualTo("2026-11-25T10:40:00Z");
    }

    @Test
    @DisplayName("timeline derives a status for each row")
    void timelineDerivesStatusPerRow() {
        UUID uid = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        Tier plus = Tier.builder().tierId(UUID.randomUUID()).code("PLUS").title("Plus").level(1).build();
        Tier free = Tier.builder().tierId(UUID.randomUUID()).code("FREE").title("Free").level(0).build();
        TierPlan plan = planOf(plus, 1, 100_000);

        UserTier running = UserTier.builder().id(UUID.randomUUID()).tier(plus).plan(plan)
                .startTime(now.minusDays(10)).endTime(now.plusDays(20)).build();
        UserTier queued = UserTier.builder().id(UUID.randomUUID()).tier(plus).plan(plan)
                .startTime(now.plusDays(20)).endTime(now.plusDays(51)).build();
        UserTier replacedRow = UserTier.builder().id(UUID.randomUUID()).tier(plus).plan(plan)
                .startTime(now.minusDays(40)).endTime(now.minusDays(10))
                .endedAt(now.minusDays(10)).endedReason(SubscriptionEndReason.REPLACED)
                .replacedBy(running).build();
        UserTier freeRow = UserTier.builder().id(UUID.randomUUID()).tier(free)
                .startTime(now.minusDays(15)).build();
        when(userTierRepository.findTimelineByUid(uid))
                .thenReturn(List.of(queued, running, replacedRow, freeRow));

        List<SubscriptionResponse> result = paymentService.getMySubscriptions(uid);

        assertThat(result).extracting(SubscriptionResponse::getStatus)
                .containsExactly("SCHEDULED", "ACTIVE", "REPLACED", "ACTIVE");
        assertThat(result.get(2).getEndedReason()).isEqualTo("REPLACED");
        assertThat(result.get(2).getReplacedById()).isEqualTo(running.getId().toString());
        assertThat(result.get(0).getPlanId()).isEqualTo(plan.getPlanId().toString());
        assertThat(result.get(0).getDurationMonths()).isEqualTo(1);
        SubscriptionResponse free0 = result.get(3);
        assertThat(free0.getPlanId()).isNull();
        assertThat(free0.getEndTime()).isNull();
        assertThat(free0.getTierCode()).isEqualTo("FREE");
    }
}
