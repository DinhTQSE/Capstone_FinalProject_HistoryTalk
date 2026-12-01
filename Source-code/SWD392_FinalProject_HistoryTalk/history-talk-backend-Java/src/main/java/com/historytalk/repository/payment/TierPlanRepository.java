package com.historytalk.repository.payment;

import com.historytalk.entity.payment.TierPlan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface TierPlanRepository extends JpaRepository<TierPlan, UUID> {

    /** Active plans of active paid tiers, cheapest tier first, shortest duration first. */
    @Query("""
            SELECT p FROM TierPlan p JOIN FETCH p.tier t
            WHERE p.isActive = true AND p.deletedAt IS NULL
              AND t.isActive = true AND t.deletedAt IS NULL
              AND t.level > 0
            ORDER BY t.level, p.durationMonths
            """)
    List<TierPlan> findPurchasable();

    boolean existsByTier_TierIdAndDurationMonthsAndDeletedAtIsNull(UUID tierId, Integer durationMonths);

    boolean existsByTier_TierIdAndDurationMonthsAndDeletedAtIsNullAndPlanIdNot(UUID tierId, Integer durationMonths, UUID planId);

    @Query("""
            SELECT p FROM TierPlan p JOIN FETCH p.tier t
            WHERE p.deletedAt IS NULL AND t.deletedAt IS NULL
            ORDER BY t.level, p.durationMonths
            """)
    List<TierPlan> findAllNotDeleted();
}
