package com.historytalk.repository.payment;

import com.historytalk.entity.payment.Tier;
import com.historytalk.repository.dashboard.DashboardTierUsersProjection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository("paymentTierRepository")
public interface TierRepository extends JpaRepository<Tier, UUID> {
    List<Tier> findByIsActiveTrueAndDeletedAtIsNull();
    java.util.Optional<Tier> findByCodeAndIsActiveTrueAndDeletedAtIsNull(String code);

    long countByIsActiveTrueAndDeletedAtIsNull();

    @Query("""
            SELECT DISTINCT t FROM PaymentTier t LEFT JOIN FETCH t.plans
            WHERE t.deletedAt IS NULL
            ORDER BY t.level
            """)
    List<Tier> findAllNotDeletedWithPlans();

    @Query("""
            SELECT t FROM PaymentTier t LEFT JOIN FETCH t.plans
            WHERE t.tierId = :tierId AND t.deletedAt IS NULL
            """)
    java.util.Optional<Tier> findNotDeletedWithPlansById(@org.springframework.data.repository.query.Param("tierId") UUID tierId);

    boolean existsByCodeAndDeletedAtIsNull(String code);

    boolean existsByCodeAndDeletedAtIsNullAndTierIdNot(String code, UUID tierId);

    boolean existsByLevelAndDeletedAtIsNull(Integer level);

    boolean existsByLevelAndDeletedAtIsNullAndTierIdNot(Integer level, UUID tierId);

    @Query(value = """
            SELECT MIN(CAST(t.tier_id AS text)) AS "tierId",
                   LOWER(t.title) AS "tierTitle",
                   COUNT(DISTINCT u.uid) AS users
            FROM tier t
            LEFT JOIN user_tier ut
              ON ut.tier_id = t.tier_id
             AND ut.deleted_at IS NULL
             AND ut.is_active = true
             AND ut.start_time <= (now() AT TIME ZONE 'UTC')
             AND (ut.end_time IS NULL OR ut.end_time > (now() AT TIME ZONE 'UTC'))
             AND t.level > 0
            LEFT JOIN "user" u
              ON (
                  (t.level > 0 AND u.uid = ut.uid)
                  OR
                  (t.level = 0 AND NOT EXISTS (
                      SELECT 1
                      FROM user_tier ut2
                      JOIN tier t2 ON t2.tier_id = ut2.tier_id
                      WHERE ut2.uid = u.uid
                        AND ut2.deleted_at IS NULL
                        AND ut2.is_active = true
                        AND ut2.start_time <= (now() AT TIME ZONE 'UTC')
                        AND (ut2.end_time IS NULL OR ut2.end_time > (now() AT TIME ZONE 'UTC'))
                        AND t2.deleted_at IS NULL
                        AND t2.level > 0
                  ))
              )
             AND u.deleted_at IS NULL
             AND u.role = 'CUSTOMER'
            WHERE t.deleted_at IS NULL
            GROUP BY LOWER(t.title)
            ORDER BY users DESC, "tierTitle" ASC
            """, nativeQuery = true)
    List<DashboardTierUsersProjection> countCustomerUsersByTier();

    @Query(value = """
            SELECT COUNT(DISTINCT u.uid)
            FROM "user" u
            JOIN user_tier ut ON ut.uid = u.uid
            JOIN tier t ON t.tier_id = ut.tier_id
            WHERE u.deleted_at IS NULL
              AND u.role = 'CUSTOMER'
              AND ut.deleted_at IS NULL
              AND ut.is_active = true
              AND ut.start_time <= (now() AT TIME ZONE 'UTC')
              AND (ut.end_time IS NULL OR ut.end_time > (now() AT TIME ZONE 'UTC'))
              AND t.deleted_at IS NULL
              AND t.level > 0
            """, nativeQuery = true)
    long countCurrentPaidCustomers();

    @Query(value = """
            SELECT COUNT(DISTINCT u.uid)
            FROM "user" u
            WHERE u.deleted_at IS NULL
              AND u.role = 'CUSTOMER'
              AND NOT EXISTS (
                  SELECT 1
                  FROM user_tier ut
                  JOIN tier t ON t.tier_id = ut.tier_id
                  WHERE ut.uid = u.uid
                    AND ut.deleted_at IS NULL
                    AND ut.is_active = true
                    AND ut.start_time <= (now() AT TIME ZONE 'UTC')
                    AND (ut.end_time IS NULL OR ut.end_time > (now() AT TIME ZONE 'UTC'))
                    AND t.deleted_at IS NULL
                    AND t.level > 0
              )
            """, nativeQuery = true)
    long countCurrentFreeCustomers();
}
