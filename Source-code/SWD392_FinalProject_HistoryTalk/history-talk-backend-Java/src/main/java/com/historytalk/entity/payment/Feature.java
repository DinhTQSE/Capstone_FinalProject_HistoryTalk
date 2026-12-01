package com.historytalk.entity.payment;

import jakarta.persistence.*;
import lombok.*;

/**
 * Catalog entry for a feature a tier can grant (see {@code FeatureCode}).
 */
@Entity(name = "PaymentFeature")
@Table(name = "feature", schema = "historical_schema")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Feature {

    @Id
    @Column(name = "code", length = 30, nullable = false, updatable = false)
    private String code;

    @Column(name = "name", length = 100, nullable = false)
    private String name;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Builder.Default
    @Column(name = "display_order", nullable = false)
    private Integer displayOrder = 0;
}
