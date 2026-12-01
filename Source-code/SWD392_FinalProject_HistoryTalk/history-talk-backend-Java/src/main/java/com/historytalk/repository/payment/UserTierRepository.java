package com.historytalk.repository.payment;

import com.historytalk.entity.payment.UserTier;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserTierRepository extends JpaRepository<UserTier, UUID> {

    Optional<UserTier> findByPaymentOrder_OrderId(UUID orderId);

    /**
     * Returns the highest-priority active and non-expired subscription for a user
     * (the free plan, level = 0, never expires: its endTime is ignored).
     * Paid tiers (level > 0) are preferred over free (level = 0) via ORDER BY tier.level DESC.
     * Use this for read-only profile mapping and subscription guard checks (no lock needed).
     */
    @Query("""
            SELECT ut FROM UserTier ut
            JOIN FETCH ut.tier t
            WHERE ut.user.uid = :uid
              AND ut.isActive = true
              AND ut.deletedAt IS NULL
              AND ut.startTime <= :now
              AND (ut.endTime IS NULL OR ut.endTime > :now)
            ORDER BY t.level DESC
            LIMIT 1
        """)
    Optional<UserTier> findCurrentActiveByUid(@Param("uid") UUID uid,
                                               @Param("now") LocalDateTime now);

    /**
     * Returns paid rows (level > 0) that are running or queued (not yet ended), in start order.
     * Unlike the active queries it does not require startTime <= now, so queued rows are included.
     */
    @Query("""
            SELECT ut FROM UserTier ut
            JOIN FETCH ut.tier t
            LEFT JOIN FETCH ut.plan
            LEFT JOIN FETCH ut.paymentOrder
            WHERE ut.user.uid = :uid
              AND ut.isActive = true
              AND ut.deletedAt IS NULL
              AND t.level > 0
              AND ut.endTime > :now
            ORDER BY ut.startTime ASC
        """)
    List<UserTier> findPaidChainByUid(@Param("uid") UUID uid,
                                      @Param("now") LocalDateTime now);

    /**
     * Returns all active and non-expired subscriptions for a user (the free plan never expires).
     * Used for cumulative token calculations across multiple active packages.
     */
    @Query("""
            SELECT ut FROM UserTier ut
            JOIN FETCH ut.tier t
            WHERE ut.user.uid = :uid
              AND ut.isActive = true
              AND ut.deletedAt IS NULL
              AND ut.startTime <= :now
              AND (ut.endTime IS NULL OR ut.endTime > :now)
        """)
    List<UserTier> findAllActiveByUid(@Param("uid") UUID uid,
                                       @Param("now") LocalDateTime now);

    /**
     * Pessimistic-write version of findCurrentActiveByUid (same free-plan rule).
     * Currently unused.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT ut FROM UserTier ut
            JOIN FETCH ut.tier t
            WHERE ut.user.uid = :uid
              AND ut.isActive = true
              AND ut.deletedAt IS NULL
              AND ut.startTime <= :now
              AND (ut.endTime IS NULL OR ut.endTime > :now)
            ORDER BY t.level DESC
            LIMIT 1
        """)
    Optional<UserTier> findCurrentActiveByUidForUpdate(@Param("uid") UUID uid,
                                                        @Param("now") LocalDateTime now);

    /**
     * Returns all PAID (tier.level > 0) UserTier rows that are still flagged isActive
     * but whose endTime has already passed.
     * Used by PaymentExpiryScheduler to flip isActive = false after the period ends.
     * Free-tier rows (level = 0) are intentionally excluded — they are never expired.
     */
    @Query("""
            SELECT ut FROM UserTier ut
            JOIN ut.tier t
            WHERE ut.isActive = true
              AND ut.deletedAt IS NULL
              AND ut.endTime <= :now
              AND t.level > 0
        """)
    List<UserTier> findExpiredPaidSubscriptions(@Param("now") LocalDateTime now);

    /**
     * Count of all active, non-expired paid subscriptions.
     * Used by the dashboard.
     */
    @Query("""
            SELECT COUNT(ut)
            FROM UserTier ut
            JOIN ut.tier t
            JOIN ut.user u
            WHERE ut.isActive = true
              AND ut.deletedAt IS NULL
              AND ut.startTime <= :now
              AND ut.endTime >= :now
              AND t.level > 0
              AND u.role = 'CUSTOMER'
        """)
    long countActiveSubscriptions(@Param("now") LocalDateTime now);

    /**
     * Count of paid subscriptions expiring before :until.
     * Used by the dashboard for "expiring soon" metric.
     */
    @Query("""
            SELECT COUNT(ut)
            FROM UserTier ut
            JOIN ut.tier t
            JOIN ut.user u
            WHERE ut.isActive = true
              AND ut.deletedAt IS NULL
              AND ut.startTime <= :now
              AND ut.endTime >= :now
              AND ut.endTime < :until
              AND t.level > 0
              AND u.role = 'CUSTOMER'
        """)
    long countExpiringSoonSubscriptions(
            @Param("now") LocalDateTime now,
            @Param("until") LocalDateTime until);

    /**
     * Returns every non-deleted subscription row of a user (running, queued, expired, replaced,
     * cancelled), newest start first. Used for the customer's subscription timeline.
     */
    @Query("""
            SELECT ut FROM UserTier ut
            JOIN FETCH ut.tier
            LEFT JOIN FETCH ut.plan
            LEFT JOIN FETCH ut.paymentOrder
            LEFT JOIN FETCH ut.replacedBy
            WHERE ut.user.uid = :uid
              AND ut.deletedAt IS NULL
            ORDER BY ut.startTime DESC
        """)
    List<UserTier> findTimelineByUid(@Param("uid") UUID uid);
}
