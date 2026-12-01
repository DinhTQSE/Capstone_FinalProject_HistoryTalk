package com.historytalk.entity.payment;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A purchasable duration/price of a Tier (e.g. PLUS for 1 month, PLUS for 12 months).
 */
@Entity
@Table(name = "tier_plan", schema = "historical_schema")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TierPlan {

    @Id
    @GeneratedValue
    @UuidGenerator
    @Column(name = "plan_id", columnDefinition = "uuid", updatable = false, nullable = false)
    private UUID planId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tier_id", nullable = false)
    private Tier tier;

    @Column(name = "duration_months", nullable = false)
    private Integer durationMonths;

    /** Price in VND */
    @Column(name = "price", nullable = false)
    private Integer price;

    @Column(name = "label", length = 100)
    private String label;

    @Builder.Default
    @Column(name = "display_order", nullable = false)
    private Integer displayOrder = 0;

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
}
