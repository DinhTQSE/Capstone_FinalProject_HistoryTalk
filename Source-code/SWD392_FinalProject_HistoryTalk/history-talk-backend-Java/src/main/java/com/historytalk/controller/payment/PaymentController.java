package com.historytalk.controller.payment;

import com.historytalk.dto.ApiResponse;
import com.historytalk.dto.PaginatedResponse;
import com.historytalk.dto.payment.AdminPaymentHistoryResponse;
import com.historytalk.dto.payment.CreatePaymentRequest;
import com.historytalk.dto.payment.CreatePaymentResponse;
import com.historytalk.dto.payment.PaymentHistoryResponse;
import com.historytalk.dto.payment.PayOSReturnRequest;
import com.historytalk.dto.payment.PayOSReturnResponse;
import com.historytalk.dto.payment.SubscriptionResponse;
import com.historytalk.dto.payment.TierResponse;
import com.historytalk.dto.payment.UpgradeQuoteResponse;
import com.historytalk.entity.enums.PaymentOrderStatus;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.service.payment.PaymentService;
import com.historytalk.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/payments")
public class PaymentController {
    private final PaymentService paymentService;

    /**
     * Creates a PayOS payment link for the given tier.
     * Requires CUSTOMER role (SCHOOL_ADMIN buys tokens through the school top-up flow).
     * The user's uid is read from the JWT via SecurityUtils.
     */
    @PostMapping("/checkout")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<ApiResponse<CreatePaymentResponse>> createCheckout(
            @RequestBody CreatePaymentRequest request) throws Exception {
        UUID uid = UUID.fromString(SecurityUtils.getUserId());
        CreatePaymentResponse response = paymentService.createPayOSCheckout(uid, request.resolvedPlanId());
        return ResponseEntity.ok(ApiResponse.success(response, "Tạo phiên thanh toán thành công"));
    }

    /**
     * Previews the price of buying the given tier. If the user has an active paid plan and the
     * target is a higher level (or a longer plan of the same level), the unused part of the
     * current plan is deducted as credit. Downgrades return 400.
     */
    @GetMapping("/upgrade-quote")
    @PreAuthorize("hasAnyRole('CUSTOMER','SCHOOL_ADMIN')")
    public ResponseEntity<ApiResponse<UpgradeQuoteResponse>> getUpgradeQuote(@RequestParam(required = false) String planId,
            @RequestParam(required = false) @Deprecated String tierId) {
        boolean hasPlan = planId != null && !planId.isBlank();
        boolean hasTier = tierId != null && !tierId.isBlank();
        if (hasPlan == hasTier) {
            throw new InvalidRequestException("Cần truyền đúng một trong hai tham số planId hoặc tierId");
        }
        UUID uid = UUID.fromString(SecurityUtils.getUserId());
        UpgradeQuoteResponse response = paymentService.getUpgradeQuote(uid, hasPlan ? planId : tierId);
        return ResponseEntity.ok(ApiResponse.success(response, "Tính giá nâng cấp gói thành công"));
    }

    /**
     * Returns the authenticated customer's own payment order history, newest first.
     * Requires CUSTOMER role.
     */
    @GetMapping("/me")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<ApiResponse<List<PaymentHistoryResponse>>> getMyPaymentHistory() {
        UUID uid = UUID.fromString(SecurityUtils.getUserId());
        List<PaymentHistoryResponse> history = paymentService.getMyPaymentHistory(uid);
        return ResponseEntity.ok(ApiResponse.success(history, "Lấy lịch sử thanh toán thành công"));
    }

    /**
     * Returns the authenticated customer's subscription timeline (running, queued, past), newest first.
     * Requires CUSTOMER role.
     */
    @GetMapping("/me/subscriptions")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ResponseEntity<ApiResponse<List<SubscriptionResponse>>> getMySubscriptions() {
        UUID uid = UUID.fromString(SecurityUtils.getUserId());
        return ResponseEntity.ok(ApiResponse.success(paymentService.getMySubscriptions(uid), "Lấy lịch sử gói hội viên thành công"));
    }

    /**
     * Returns all customers' payment order history for SYSTEM_ADMIN.
     * Optional query params: status, userId.
     * Results are paginated (page 0-indexed, default size 20), newest first.
     */
    @GetMapping("/history")
    @PreAuthorize("hasRole('SYSTEM_ADMIN')")
    public ResponseEntity<ApiResponse<PaginatedResponse<AdminPaymentHistoryResponse>>> getAllPaymentHistory(
            @RequestParam(required = false) PaymentOrderStatus status,
            @RequestParam(required = false) UUID userId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        var pageable = PageRequest.of(Math.max(0, page - 1), size);
        var data = paymentService.getAllPaymentHistory(status, userId, pageable);
        return ResponseEntity.ok(ApiResponse.success(data, "Lấy lịch sử thanh toán thành công"));
    }

    /**
     * Plan catalog: active paid tiers, each with its active plans, ordered by level then duration.
     * Public — no authentication required.
     */
    @GetMapping("/plans")
    public ResponseEntity<ApiResponse<List<com.historytalk.dto.gamification.TierResponse>>> listPlans() {
        return ResponseEntity.ok(ApiResponse.success(paymentService.listPlanCatalog(), "Lấy danh sách gói hội viên thành công"));
    }

    /** Compat flat list: one entry per purchasable plan. Public. */
    @GetMapping("/tiers")
    public ResponseEntity<ApiResponse<List<TierResponse>>> listTiers() {
        List<TierResponse> tiers = paymentService.listActiveTiers();
        return ResponseEntity.ok(ApiResponse.success(tiers, "Lấy danh sách gói hội viên thành công"));
    }

    /**
     * Processes the PayOS return-URL callback forwarded by the frontend.
     *
     * When PayOS redirects the user's browser to cancelUrl or returnUrl, the
     * frontend receives query params (code, id, cancel, status, orderCode) and
     * must POST them here so the backend can update the order status for the UI
     * without waiting for the async webhook.
     *
     * Requires authentication — the order ownership is validated against the
     * authenticated user's uid so that users cannot update each other's orders.
     *
     * This endpoint does NOT upgrade the user's tier; that remains exclusively
     * in the webhook path which performs HMAC verification.
     */
    @PostMapping("/payos/return")
    public ResponseEntity<ApiResponse<PayOSReturnResponse>> handlePayOSReturn(
            @RequestBody PayOSReturnRequest request) {
        UUID uid = UUID.fromString(SecurityUtils.getUserId());
        PayOSReturnResponse response = paymentService.handlePayOSReturn(uid, request);
        return ResponseEntity.ok(ApiResponse.success(response, response.getMessage()));
    }

    @GetMapping({"/payos/order/{orderCode}", "/payos/orders/{orderCode}"})
    public ResponseEntity<ApiResponse<?>> getPayOSOrderInfo(@PathVariable Long orderCode) {
        UUID uid = UUID.fromString(SecurityUtils.getUserId());
        var history = paymentService.getMyPaymentHistory(uid);
        var order = history.stream()
                .filter(h -> h.getOrderCode() != null && h.getOrderCode().equals(orderCode))
                .findFirst()
                .orElse(null);
        return ResponseEntity.ok(ApiResponse.success(order, "Lấy thông tin đơn hàng thành công"));
    }
}
