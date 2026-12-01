package com.historytalk.service.payment;

import com.historytalk.config.PayOSConfig;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.payment.AdminPaymentHistoryResponse;
import com.historytalk.dto.payment.CreatePaymentResponse;
import com.historytalk.dto.payment.PaymentHistoryResponse;
import com.historytalk.dto.payment.PayOSReturnRequest;
import com.historytalk.dto.payment.PayOSReturnResponse;
import com.historytalk.dto.gamification.TierPlanResponse;
import com.historytalk.dto.payment.TierResponse;
import com.historytalk.dto.payment.SubscriptionResponse;
import com.historytalk.entity.enums.SubscriptionStatus;
import com.historytalk.dto.payment.UpgradeQuoteResponse;
import com.historytalk.dto.school.CreateSchoolTokenPurchaseRequest;
import com.historytalk.dto.school.SchoolTokenPurchaseHistoryResponse;
import com.historytalk.dto.school.SchoolTokenPurchaseResponse;
import com.historytalk.entity.enums.PaymentOrderType;
import com.historytalk.mapper.payment.TierMapper;
import com.historytalk.entity.school.School;
import com.historytalk.security.UserPrincipal;
import com.historytalk.utils.SecurityUtils;
import com.historytalk.entity.enums.PaymentOrderStatus;
import com.historytalk.entity.payment.PaymentOrder;
import com.historytalk.entity.payment.Tier;
import com.historytalk.entity.payment.TierPlan;
import com.historytalk.entity.payment.UserTier;
import com.historytalk.entity.user.User;
import com.historytalk.exception.DataConflictException;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.ResourceNotFoundException;
import com.historytalk.repository.UserRepository;
import com.historytalk.repository.payment.PaymentOrderRepository;
import com.historytalk.repository.payment.TierPlanRepository;
import com.historytalk.repository.payment.UserTierRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.payos.PayOS;
import vn.payos.model.v2.paymentRequests.CreatePaymentLinkRequest;
import vn.payos.model.v2.paymentRequests.PaymentLinkStatus;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {
    private final PayOS payOS;
    private final PayOSConfig payOSConfig;

    private final UserRepository userRepository;
    private final TierPlanRepository tierPlanRepository;
    private final PaymentOrderRepository paymentOrderRepository;
    private final UserTierRepository userTierRepository;
    private final TierUpgradeCalculator tierUpgradeCalculator;
    private final PaymentFulfillmentService paymentFulfillmentService;

    @Transactional
    public CreatePaymentResponse createPayOSCheckout(UUID uid, String planId) throws Exception {
        User user = userRepository.findById(uid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng: " + uid));

        TierPlan plan = loadPurchasablePlan(planId);
        Tier tier = plan.getTier();

        // Mid-period upgrade: the unused part of the active paid plan is deducted from the price.
        // Downgrades and same-plan purchases are rejected by the calculator.
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        UpgradeQuote quote = resolveQuote(uid, plan, now);

        // One open tier checkout per user, so two orders can never spend the same upgrade credit
        closeOpenTierOrders(uid, now);

        Instant expiredAtInstant = Instant.now().plus(15, ChronoUnit.MINUTES);
        long payosExpiredAt = expiredAtInstant.getEpochSecond();
        LocalDateTime expiredAtDb = LocalDateTime.ofInstant(
                expiredAtInstant,
                ZoneOffset.UTC
        );

        Long orderCode = generateOrderCode();
        String description = "HISTALK" + orderCode.toString().substring(orderCode.toString().length() - 6);

        boolean zeroAmount = quote.amountToPay() == 0;

        PaymentOrder order = PaymentOrder.builder()
                .user(user)
                .tier(tier)
                .plan(plan)
                .orderCode(orderCode)
                .amount(quote.amountToPay())
                .upgradeFromUserTier(replaced(quote))
                .upgradeCreditAmount(quote.kind() == PurchaseKind.UPGRADE ? quote.creditAmount() : null)
                .bonusDays(quote.bonusDays())
                .description(description)
                .status(PaymentOrderStatus.PENDING)
                .expiredAt(expiredAtDb)
                .isActive(true)
                .build();

        // Flush now: a concurrent checkout hits ux_payment_order_one_pending_tier here, before a PayOS link exists
        try {
            paymentOrderRepository.saveAndFlush(order);
        } catch (DataIntegrityViolationException e) {
            throw new DataConflictException("Bạn đang có một phiên thanh toán khác đang mở. Vui lòng thử lại.");
        }

        if (zeroAmount) {
            // Credit covers the whole plan: nothing to charge, so skip PayOS and activate right away.
            // The order went in as PENDING above, so the one-pending index serialises concurrent checkouts: a
            // second one waits for the first to commit. Re-read the chain afterwards; if it changed, the credit
            // was already spent and this checkout is refused (everything rolls back).
            UpgradeQuote fresh = resolveQuote(uid, plan, now);
            if (fresh.kind() != PurchaseKind.UPGRADE || fresh.amountToPay() != 0
                    || !replacedIds(fresh).equals(replacedIds(quote))) {
                throw new DataConflictException("Gói của bạn vừa thay đổi. Vui lòng tải lại và thử lại.");
            }
            order.setStatus(PaymentOrderStatus.PAID);
            order.setPaidAt(now);
            order.setExpiredAt(null);
            paymentOrderRepository.save(order);
            // On failure the exception rolls this whole checkout back (order, closed old orders); no money was
            // taken, so the user can simply retry.
            if (!paymentFulfillmentService.fulfillLockedPaidOrder(order)) {
                throw new DataConflictException("Không thể kích hoạt gói. Vui lòng thử lại sau.");
            }
            log.info("Activated 0 VND upgrade without PayOS: orderCode={}, user={}, tier={}, bonusDays={}",
                    orderCode, uid, tier.getTitle(), quote.bonusDays());
            return CreatePaymentResponse.builder()
                    .orderId(order.getOrderId().toString())
                    .orderCode(order.getOrderCode())
                    .amount(0)
                    .originalAmount(quote.originalAmount())
                    .upgradeCreditAmount(quote.creditAmount())
                    .bonusDays(quote.bonusDays())
                    .status(order.getStatus().name())
                    .build();
        }

        CreatePaymentLinkRequest request = CreatePaymentLinkRequest.builder()
                .orderCode(orderCode)
                .amount((long) quote.amountToPay())
                .description(description)
                .returnUrl(payOSConfig.getReturnUrl())
                .cancelUrl(payOSConfig.getCancelUrl())
                .expiredAt(payosExpiredAt)
                .build();

        var paymentLink = payOS.paymentRequests().create(request);

        order.setPaymentLinkId(paymentLink.getPaymentLinkId());
        order.setCheckoutUrl(paymentLink.getCheckoutUrl());
        order.setQrCode(paymentLink.getQrCode());

        paymentOrderRepository.save(order);
        log.info("Created PayOS checkout: orderCode={}, user={}, tier={}, amount={}, upgradeCredit={}",
                orderCode, uid, tier.getTitle(), quote.amountToPay(), quote.creditAmount());

        return CreatePaymentResponse.builder()
                .orderId(order.getOrderId().toString())
                .orderCode(order.getOrderCode())
                .paymentLinkId(order.getPaymentLinkId())
                .checkoutUrl(order.getCheckoutUrl())
                .qrCode(order.getQrCode())
                .amount(order.getAmount())
                .originalAmount(quote.originalAmount())
                .upgradeCreditAmount(quote.creditAmount())
                .bonusDays(quote.bonusDays())
                .status(order.getStatus().name())
                .expiredAt(order.getExpiredAt() != null ? order.getExpiredAt().toString() : null)
                .build();
    }

    /**
     * Closes the user's open tier checkout before a new one is created (TECH-GUIDE §4.1: no double fulfillment).
     * Each order is re-read under its row lock; an order already closed meanwhile is left alone. If PayOS refuses
     * the cancel, its own link status decides: already cancelled/expired is recorded locally, anything else
     * (paid, processing) means the old order may still be fulfilled, so the new checkout is refused.
     */
    private void closeOpenTierOrders(UUID uid, LocalDateTime now) {
        List<Long> openCodes = paymentOrderRepository.findOrderCodesByUserAndStatusAndType(
                uid, PaymentOrderStatus.PENDING, PaymentOrderType.TIER_SUBSCRIPTION);
        for (Long code : openCodes) {
            PaymentOrder open = paymentOrderRepository.findByOrderCodeForUpdate(code)
                    .filter(o -> o.getStatus() == PaymentOrderStatus.PENDING)
                    .orElse(null);
            if (open == null) {
                continue;
            }
            if (open.getExpiredAt() != null && !open.getExpiredAt().isAfter(now)) {
                open.setStatus(PaymentOrderStatus.EXPIRED);
            } else {
                open.setStatus(cancelAtPayOS(code));
            }
            // Flush now: Hibernate runs INSERTs before UPDATEs, so an unflushed close would let the new
            // PENDING row hit ux_payment_order_one_pending_tier while this row is still PENDING in the DB
            paymentOrderRepository.saveAndFlush(open);
            log.info("Closed open tier order before new checkout: orderCode={}, user={}, status={}",
                    code, uid, open.getStatus());
        }
    }

    private PaymentOrderStatus cancelAtPayOS(Long orderCode) {
        try {
            payOS.paymentRequests().cancel(orderCode, "Thay bằng phiên thanh toán mới");
            return PaymentOrderStatus.CANCELLED;
        } catch (Exception cancelError) {
            PaymentLinkStatus linkStatus;
            try {
                linkStatus = payOS.paymentRequests().get(orderCode).getStatus();
            } catch (Exception getError) {
                linkStatus = null;
            }
            if (linkStatus == PaymentLinkStatus.CANCELLED) {
                return PaymentOrderStatus.CANCELLED;
            }
            if (linkStatus == PaymentLinkStatus.EXPIRED) {
                return PaymentOrderStatus.EXPIRED;
            }
            log.warn("PayOS refused to cancel order {} (link status={})", orderCode, linkStatus, cancelError);
            throw new DataConflictException(
                    "Phiên thanh toán trước của bạn đang được xử lý. Vui lòng thử lại sau ít phút.");
        }
    }

    /**
     * Previews the price of buying a tier for the user, including the prorated credit
     * from the active paid plan when this is a mid-period upgrade. Saves nothing.
     */
    @Transactional(readOnly = true)
    public UpgradeQuoteResponse getUpgradeQuote(UUID uid, String planId) {
        TierPlan plan = loadPurchasablePlan(planId);
        Tier tier = plan.getTier();
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        List<UserTier> chain = userTierRepository.findPaidChainByUid(uid, now);
        UpgradeQuote quote = tierUpgradeCalculator.quote(chain, plan, now);
        // The "current" subscription is the running paid row, for renewals and upgrades alike
        UserTier current = running(chain);
        LocalDateTime chainEnd = chain.isEmpty() ? null : chain.get(chain.size() - 1).getEndTime();

        return UpgradeQuoteResponse.builder()
                .currentTierId(current != null && current.getPlan() != null
                        ? current.getPlan().getPlanId().toString() : null)
                .currentTierTitle(current != null ? current.getTier().getTitle() : null)
                .currentTierNoMonth(current != null && current.getPlan() != null
                        ? current.getPlan().getDurationMonths() : null)
                .currentEndTime(chainEnd != null ? formatUtcIso(chainEnd) : null)
                .currentDaysRemaining(SubscriptionDays.remaining(chainEnd, now))
                .bonusDays(quote.bonusDays())
                .targetTierId(plan.getPlanId().toString())
                .targetPlanId(plan.getPlanId().toString())
                .targetTierCode(tier.getCode())
                .targetTierTitle(tier.getTitle())
                .targetTierNoMonth(plan.getDurationMonths())
                .originalAmount(quote.originalAmount())
                .creditAmount(quote.creditAmount())
                .amountToPay(quote.amountToPay())
                .upgrade(quote.kind() == PurchaseKind.UPGRADE)
                .kind(quote.kind().name())
                .startTime(formatUtcIso(quote.startTime()))
                .build();
    }

    private static UserTier running(List<UserTier> chain) {
        return chain.isEmpty() ? null : chain.get(0);
    }

    private TierPlan loadPurchasablePlan(String planId) {
        TierPlan plan = tierPlanRepository.findById(UUID.fromString(planId))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy gói hội viên: " + planId));
        Tier tier = plan.getTier();

        if (!Boolean.TRUE.equals(plan.getIsActive()) || plan.getDeletedAt() != null
                || tier == null || !Boolean.TRUE.equals(tier.getIsActive()) || tier.getDeletedAt() != null) {
            throw new InvalidRequestException("Gói hội viên đã ngừng hoạt động hoặc đã bị xóa");
        }

        if (!tier.isPaid()) {
            throw new InvalidRequestException("Gói miễn phí không cần thanh toán");
        }
        return plan;
    }

    /** Prices the purchase against the user's paid chain (running + queued rows). */
    private UpgradeQuote resolveQuote(UUID uid, TierPlan target, LocalDateTime now) {
        return tierUpgradeCalculator.quote(userTierRepository.findPaidChainByUid(uid, now), target, now);
    }

    private static List<UUID> replacedIds(UpgradeQuote quote) {
        return quote.replacedSubscriptions().stream().map(UserTier::getId).toList();
    }

    private static UserTier replaced(UpgradeQuote quote) {
        return quote.kind() == PurchaseKind.UPGRADE ? quote.replacedSubscriptions().get(0) : null;
    }

    @Transactional(readOnly = true)
    public List<SubscriptionResponse> getMySubscriptions(UUID uid) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        return userTierRepository.findTimelineByUid(uid).stream()
                .map(ut -> SubscriptionResponse.builder()
                        .id(ut.getId().toString())
                        .tierCode(ut.getTier().getCode())
                        .tierTitle(ut.getTier().getTitle())
                        .planId(ut.getPlan() != null ? ut.getPlan().getPlanId().toString() : null)
                        .durationMonths(ut.getPlan() != null ? ut.getPlan().getDurationMonths() : null)
                        .startTime(formatUtcIso(ut.getStartTime()))
                        .endTime(formatUtcIso(ut.getEndTime()))
                        .status(SubscriptionStatus.of(ut, now).name())
                        .endedAt(formatUtcIso(ut.getEndedAt()))
                        .endedReason(ut.getEndedReason() != null ? ut.getEndedReason().name() : null)
                        .replacedById(ut.getReplacedBy() != null ? ut.getReplacedBy().getId().toString() : null)
                        .orderCode(ut.getPaymentOrder() != null ? ut.getPaymentOrder().getOrderCode() : null)
                        .build())
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PaymentHistoryResponse> getMyPaymentHistory(UUID uid) {
        List<PaymentOrder> orders = paymentOrderRepository.findByUser_UidOrderByCreatedAtDesc(uid);

        return orders.stream()
                .map(o -> PaymentHistoryResponse.builder()
                        .orderId(o.getOrderId().toString())
                        .orderCode(o.getOrderCode())
                        .tierId(resolveTierId(o))
                        .tierTitle(resolveTierTitle(o))
                        .amount(o.getAmount())
                        .status(o.getStatus().name())
                        .paymentLinkId(o.getPaymentLinkId())
                        .createdAt(formatUtcIso(o.getCreatedAt()))
                        .paidAt(formatUtcIso(o.getPaidAt()))
                        .expiredAt(formatUtcIso(o.getExpiredAt()))
                        .build())
                .toList();
    }

    @Transactional(readOnly = true)
    public PaginatedResponse<AdminPaymentHistoryResponse> getAllPaymentHistory(
            PaymentOrderStatus status,
            UUID userId,
            Pageable pageable) {

        Page<PaymentOrder> page = paymentOrderRepository.findAllForAdmin(status, userId, pageable);

        List<AdminPaymentHistoryResponse> content = page.getContent().stream()
                .map(o -> AdminPaymentHistoryResponse.builder()
                        .orderId(o.getOrderId().toString())
                        .orderCode(o.getOrderCode())
                        .tierId(resolveTierId(o))
                        .tierTitle(resolveTierTitle(o))
                        .amount(o.getAmount())
                        .status(o.getStatus().name())
                        .fulfillmentStatus(o.getFulfillmentStatus() != null ? o.getFulfillmentStatus().name() : null)
                        .fulfilledAt(formatUtcIso(o.getFulfilledAt()))
                        .fulfillmentAttempts(o.getFulfillmentAttempts())
                        .fulfillmentError(o.getFulfillmentError())
                        .paymentLinkId(o.getPaymentLinkId())
                        .createdAt(formatUtcIso(o.getCreatedAt()))
                        .paidAt(formatUtcIso(o.getPaidAt()))
                        .expiredAt(formatUtcIso(o.getExpiredAt()))
                        .userId(o.getUser().getUid().toString())
                        .userName(o.getUser().getUserName())
                        .userEmail(o.getUser().getEmail())
                        .build())
                .toList();

        return PaginatedResponse.<AdminPaymentHistoryResponse>builder()
                .content(content)
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .currentPage(page.getNumber() + 1)
                .pageSize(page.getSize())
                .hasNext(page.hasNext())
                .hasPrevious(page.hasPrevious())
                .build();
    }

    @Transactional(readOnly = true)
    public List<TierResponse> listActiveTiers() {
        return tierPlanRepository.findPurchasable().stream()
                .map(TierMapper::toTierResponse)
                .toList();
    }

    /** Plan catalog: active paid tiers (level, then insertion order of their plans) with their purchasable plans. */
    @Transactional(readOnly = true)
    public List<com.historytalk.dto.gamification.TierResponse> listPlanCatalog() {
        // findPurchasable() is ordered by tier level then duration; LinkedHashMap keeps that order
        Map<UUID, List<TierPlan>> byTier = new LinkedHashMap<>();
        for (TierPlan plan : tierPlanRepository.findPurchasable()) {
            byTier.computeIfAbsent(plan.getTier().getTierId(), k -> new ArrayList<>()).add(plan);
        }
        return byTier.values().stream().map(plans -> {
            Tier tier = plans.get(0).getTier();
            return com.historytalk.dto.gamification.TierResponse.builder()
                    .tierId(tier.getTierId())
                    .code(tier.getCode())
                    .title(tier.getTitle())
                    .level(tier.getLevel())
                    .dailyToken(tier.getDailyToken())
                    .isActive(tier.getIsActive())
                    .plans(plans.stream().map(p -> TierPlanResponse.builder()
                            .planId(p.getPlanId())
                            .tierId(tier.getTierId())
                            .durationMonths(p.getDurationMonths())
                            .price(p.getPrice())
                            .label(p.getLabel())
                            .displayOrder(p.getDisplayOrder())
                            .isActive(p.getIsActive())
                            .build()).toList())
                    .build();
        }).toList();
    }

    @Transactional
    public PayOSReturnResponse handlePayOSReturn(UUID uid, PayOSReturnRequest request) {
        PaymentOrder order = paymentOrderRepository.findByOrderCode(request.getOrderCode())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy đơn thanh toán: " + request.getOrderCode()));

        if (!order.getUser().getUid().equals(uid)) {
            throw new InvalidRequestException("Đơn thanh toán không thuộc về người dùng này");
        }

        PaymentOrderStatus current = order.getStatus();

        if (isTerminal(current)) {
            log.info("PayOS return: order {} already terminal ({}), skipping",
                    order.getOrderCode(), current);
            return buildResponse(order.getOrderCode(), current);
        }

        PaymentOrderStatus resolved = resolveStatus(request);

        if (resolved == PaymentOrderStatus.CANCELLED) {
            order.setStatus(PaymentOrderStatus.CANCELLED);
            paymentOrderRepository.save(order);
            log.info("PayOS return: order {} marked CANCELLED (user-initiated)", order.getOrderCode());
            return buildResponse(order.getOrderCode(), PaymentOrderStatus.CANCELLED);
        }

        if (resolved == PaymentOrderStatus.PAID) {
            log.info("PayOS return: order {} reported PAID by frontend; waiting for verified webhook",
                    order.getOrderCode());
            return PayOSReturnResponse.builder()
                    .orderCode(order.getOrderCode())
                    .resolvedStatus(current.name())
                    .message("Thanh toán đang được xác minh. Vui lòng chờ xác nhận.")
                    .build();
        }

        log.info("PayOS return: order {} status remains {} (PayOS status={})",
                order.getOrderCode(), current, request.getStatus());
        return buildResponse(order.getOrderCode(), current);
    }

    private boolean isTerminal(PaymentOrderStatus status) {
        return status == PaymentOrderStatus.CANCELLED
                || status == PaymentOrderStatus.PAID
                || status == PaymentOrderStatus.EXPIRED
                || status == PaymentOrderStatus.FAILED;
    }

    private PaymentOrderStatus resolveStatus(PayOSReturnRequest request) {
        if (Boolean.TRUE.equals(request.getCancel())
                || "CANCELLED".equalsIgnoreCase(request.getStatus())) {
            return PaymentOrderStatus.CANCELLED;
        }
        if ("PAID".equalsIgnoreCase(request.getStatus())) {
            return PaymentOrderStatus.PAID;
        }
        return null;
    }

    private PayOSReturnResponse buildResponse(Long orderCode, PaymentOrderStatus status) {
        String message = switch (status) {
            case CANCELLED -> "Thanh toán đã bị hủy.";
            case PAID -> "Thanh toán đã được xác nhận.";
            case EXPIRED -> "Liên kết thanh toán đã hết hạn. Vui lòng tạo đơn hàng mới.";
            case FAILED -> "Thanh toán thất bại. Vui lòng thử lại.";
            default -> "Thanh toán đang chờ xử lý. Vui lòng chờ xác nhận.";
        };
        return PayOSReturnResponse.builder()
                .orderCode(orderCode)
                .resolvedStatus(status.name())
                .message(message)
                .build();
    }

    private Long generateOrderCode() {
        long millis = System.currentTimeMillis();
        int random = ThreadLocalRandom.current().nextInt(100, 999);
        return Long.parseLong(millis + "" + random);
    }

    @Transactional
    public SchoolTokenPurchaseResponse createSchoolTokenPurchase(
            CreateSchoolTokenPurchaseRequest request) throws Exception {
        String uidStr = SecurityUtils.getUserId();
        if (uidStr == null) {
            throw new InvalidRequestException("Vui lòng đăng nhập với tài khoản Quản trị viên Trường");
        }
        UUID uid = UUID.fromString(uidStr);
        User user = userRepository.findById(uid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông tin tài khoản người dùng: " + uid));

        if (user.getSchool() == null) {
            throw new InvalidRequestException("Tài khoản chưa được liên kết với bất kỳ trường học nào");
        }
        School school = user.getSchool();

        if (request.getTokens() == null || request.getTokens() < 100_000) {
            throw new InvalidRequestException("Số lượng token mua thêm tối thiểu là 100.000 tokens");
        }

        // 0.15 VND per token
        int amount = (int) Math.round(request.getTokens() * 0.15);
        if (amount < 2_000) {
            amount = 2_000;
        }

        Instant expiredAtInstant = Instant.now().plus(15, ChronoUnit.MINUTES);
        long payosExpiredAt = expiredAtInstant.getEpochSecond();
        LocalDateTime expiredAtDb = LocalDateTime.ofInstant(
                expiredAtInstant,
                ZoneOffset.UTC
        );

        Long orderCode = generateOrderCode();
        String description = "HTTOK" + orderCode.toString().substring(orderCode.toString().length() - 6);

        PaymentOrder order = PaymentOrder.builder()
                .user(user)
                .school(school)
                .orderType(PaymentOrderType.SCHOOL_TOKEN_TOPUP)
                .topupTokens(request.getTokens())
                .orderCode(orderCode)
                .amount(amount)
                .description(description)
                .status(PaymentOrderStatus.PENDING)
                .expiredAt(expiredAtDb)
                .isActive(true)
                .build();

        paymentOrderRepository.save(order);

        CreatePaymentLinkRequest payosRequest = CreatePaymentLinkRequest.builder()
                .orderCode(orderCode)
                .amount((long) amount)
                .description(description)
                .returnUrl(payOSConfig.getReturnUrl())
                .cancelUrl(payOSConfig.getCancelUrl())
                .expiredAt(payosExpiredAt)
                .build();

        var paymentLink = payOS.paymentRequests().create(payosRequest);

        order.setPaymentLinkId(paymentLink.getPaymentLinkId());
        order.setCheckoutUrl(paymentLink.getCheckoutUrl());
        order.setQrCode(paymentLink.getQrCode());

        paymentOrderRepository.save(order);
        log.info("Created PayOS school token purchase checkout: orderCode={}, school={}, tokens={}, amount={}",
                orderCode, school.getSchoolCode(), request.getTokens(), amount);

        return SchoolTokenPurchaseResponse.builder()
                .orderId(order.getOrderId().toString())
                .orderCode(order.getOrderCode())
                .schoolId(school.getId().toString())
                .schoolName(school.getName())
                .tokens(request.getTokens())
                .amount(amount)
                .paymentLinkId(order.getPaymentLinkId())
                .checkoutUrl(order.getCheckoutUrl())
                .qrCode(order.getQrCode())
                .status(order.getStatus().name())
                .expiredAt(order.getExpiredAt() != null ? order.getExpiredAt().toString() : null)
                .createdAt(order.getCreatedAt() != null ? order.getCreatedAt().toString() : null)
                .build();
    }

    @Transactional(readOnly = true)
    public PaginatedResponse<SchoolTokenPurchaseHistoryResponse> getSchoolTokenPurchaseHistory(
            Pageable pageable) {
        String uidStr = SecurityUtils.getUserId();
        if (uidStr == null) {
            throw new InvalidRequestException("Vui lòng đăng nhập với tài khoản Quản trị viên Trường");
        }
        UUID uid = UUID.fromString(uidStr);
        User user = userRepository.findById(uid)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thông tin tài khoản người dùng: " + uid));

        if (user.getSchool() == null) {
            throw new InvalidRequestException("Tài khoản chưa được liên kết với bất kỳ trường học nào");
        }
        School school = user.getSchool();

        Page<PaymentOrder> orders = paymentOrderRepository.findBySchoolIdAndOrderTypeOrderByCreatedAtDesc(
                school.getId(), PaymentOrderType.SCHOOL_TOKEN_TOPUP, pageable);

        List<SchoolTokenPurchaseHistoryResponse> items = orders.getContent().stream()
                .map(o -> SchoolTokenPurchaseHistoryResponse.builder()
                        .orderId(o.getOrderId().toString())
                        .orderCode(o.getOrderCode())
                        .schoolId(school.getId().toString())
                        .schoolName(school.getName())
                        .tokens(o.getTopupTokens())
                        .amount(o.getAmount())
                        .status(o.getStatus() != null ? o.getStatus().name() : null)
                        .fulfillmentStatus(o.getFulfillmentStatus() != null ? o.getFulfillmentStatus().name() : null)
                        .paidAt(formatUtcIso(o.getPaidAt()))
                        .createdAt(formatUtcIso(o.getCreatedAt()))
                        .build())
                .toList();

        return PaginatedResponse.<SchoolTokenPurchaseHistoryResponse>builder()
                .content(items)
                .currentPage(orders.getNumber())
                .pageSize(orders.getSize())
                .totalElements(orders.getTotalElements())
                .totalPages(orders.getTotalPages())
                .hasNext(orders.hasNext())
                .hasPrevious(orders.hasPrevious())
                .build();
    }

    private String resolveTierId(PaymentOrder order) {
        return order.getTier() != null ? order.getTier().getTierId().toString() : null;
    }

    private String resolveTierTitle(PaymentOrder order) {
        if (order.getTier() != null) {
            return order.getTier().getTitle();
        }
        if (order.getOrderType() == PaymentOrderType.SCHOOL_TOKEN_TOPUP) {
            return order.getSchool() != null
                    ? "Nạp quỹ token trường — " + order.getSchool().getName()
                    : "Nạp quỹ token trường";
        }
        return "Gói dịch vụ";
    }

    private String formatUtcIso(LocalDateTime value) {
        if (value == null) {
            return null;
        }
        return DateTimeFormatter.ISO_INSTANT.format(value.atZone(ZoneOffset.UTC).toInstant());
    }
}
