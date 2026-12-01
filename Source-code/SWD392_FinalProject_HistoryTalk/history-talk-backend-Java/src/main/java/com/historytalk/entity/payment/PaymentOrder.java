package com.historytalk.entity.payment;

import com.historytalk.entity.enums.PaymentFulfillmentStatus;
import com.historytalk.entity.enums.PaymentOrderStatus;
import com.historytalk.entity.enums.PaymentOrderType;
import com.historytalk.entity.school.School;
import com.historytalk.entity.user.User;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A payment order created when a user purchases a Tier subscription.
 * Integrates with PayOS / VNPay checkout flow.
 */
@Entity
@Table(name = "payment_order", schema = "historical_schema")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentOrder {

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "order_id", columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID orderId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "uid", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tier_id")
    private Tier tier;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "plan_id")
    private TierPlan plan;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "order_type", length = 30, nullable = false)
    private PaymentOrderType orderType = PaymentOrderType.TIER_SUBSCRIPTION;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "school_id")
    private School school;

    @Column(name = "topup_tokens")
    private Long topupTokens;

    /** External order code (bigint) from payment gateway */
    @Column(name = "order_code", nullable = false)
    private Long orderCode;

    /** Amount in VND */
    @Column(name = "amount", nullable = false)
    private Integer amount;

    /** Active paid subscription this order replaces (mid-period upgrade); null for a plain purchase */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "upgrade_from_user_tier_id")
    private UserTier upgradeFromUserTier;

    /** Prorated credit (VND) from the replaced subscription; null for a plain purchase */
    @Column(name = "upgrade_credit_amount")
    private Integer upgradeCreditAmount;

    /** Extra days appended to the purchased period (e.g. credit converted to days) */
    @Builder.Default
    @Column(name = "bonus_days", nullable = false)
    private Integer bonusDays = 0;

    /** Payment link ID from gateway (e.g. PayOS) */
    @Column(name = "payment_link_id", length = 255)
    private String paymentLinkId;

    /** URL to redirect user to complete payment */
    @Column(name = "checkout_url", length = 500)
    private String checkoutUrl;

    /** QR code string for in-app display */
    @Column(name = "qr_code", columnDefinition = "TEXT")
    private String qrCode;

    /** e.g. PENDING, PAID, CANCELLED, EXPIRED */
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 50, nullable = false)
    private PaymentOrderStatus status = PaymentOrderStatus.PENDING;

    /** Timestamp when payment was confirmed */
    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "expired_at")
    private LocalDateTime expiredAt;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "fulfillment_status", length = 50, nullable = false)
    private PaymentFulfillmentStatus fulfillmentStatus = PaymentFulfillmentStatus.PENDING;

    @Column(name = "fulfilled_at")
    private LocalDateTime fulfilledAt;

    @Builder.Default
    @Column(name = "fulfillment_attempts", nullable = false)
    private Integer fulfillmentAttempts = 0;

    @Column(name = "fulfillment_error", columnDefinition = "TEXT")
    private String fulfillmentError;

    @Column(name = "fulfillment_locked_at")
    private LocalDateTime fulfillmentLockedAt;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Builder.Default
    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @Builder.Default
    @OneToMany(mappedBy = "paymentOrder", fetch = FetchType.LAZY)
    private List<PaymentTransaction> transactions = new ArrayList<>();
}
