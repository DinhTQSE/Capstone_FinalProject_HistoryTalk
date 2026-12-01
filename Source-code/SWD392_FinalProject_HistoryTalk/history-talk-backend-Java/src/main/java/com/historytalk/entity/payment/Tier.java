package com.historytalk.entity.payment;

import com.historytalk.entity.enums.FeatureCode;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Tier subscription plan (e.g. free, plus, pro).
 */
@Entity(name = "PaymentTier")
@Table(name = "tier", schema = "historical_schema")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Tier {

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "tier_id", columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID tierId;

    /** Stable identifier, e.g. "FREE", "PLUS", "PRO" */
    @Column(name = "code", length = 50)
    private String code;

    @Column(name = "title", length = 50, nullable = false)
    private String title;

    /** Ranking; 0 = free, higher = better. A tier is paid exactly when level > 0. */
    @Column(name = "level", nullable = false)
    private Integer level;

    /** Daily token allowance */
    @Column(name = "daily_token", nullable = false)
    private Integer dailyToken;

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
    @OneToMany(mappedBy = "tier", fetch = FetchType.LAZY)
    private List<UserTier> userTiers = new ArrayList<>();

    @Builder.Default
    @OneToMany(mappedBy = "tier", fetch = FetchType.LAZY)
    private List<PaymentOrder> paymentOrders = new ArrayList<>();

    @Builder.Default
    @OneToMany(mappedBy = "tier", fetch = FetchType.LAZY)
    private List<TierPlan> plans = new ArrayList<>();

    @Builder.Default
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "tier_feature", schema = "historical_schema",
            joinColumns = @JoinColumn(name = "tier_id"))
    @Column(name = "feature_code", length = 30)
    @Enumerated(EnumType.STRING)
    private Set<FeatureCode> features = new HashSet<>();

    public boolean isPaid() {
        return level != null && level > 0;
    }
}
