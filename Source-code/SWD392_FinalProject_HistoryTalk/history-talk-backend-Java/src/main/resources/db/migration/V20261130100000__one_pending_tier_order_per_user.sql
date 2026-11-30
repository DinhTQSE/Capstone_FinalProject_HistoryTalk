-- At most one open (PENDING) tier checkout per user: blocks two upgrade orders spending the same credit.

-- 1. Close PENDING tier orders whose link already expired.
UPDATE historical_schema.payment_order
   SET status = 'EXPIRED', updated_at = (now() AT TIME ZONE 'UTC')
 WHERE status = 'PENDING'
   AND order_type = 'TIER_SUBSCRIPTION'
   AND expired_at <= (now() AT TIME ZONE 'UTC');

-- 2. Keep only the newest remaining PENDING tier order per user.
WITH ranked AS (
    SELECT order_id, ROW_NUMBER() OVER (PARTITION BY uid ORDER BY created_at DESC) AS rn
      FROM historical_schema.payment_order
     WHERE status = 'PENDING'
       AND order_type = 'TIER_SUBSCRIPTION'
)
UPDATE historical_schema.payment_order p
   SET status = 'CANCELLED', updated_at = (now() AT TIME ZONE 'UTC')
  FROM ranked r
 WHERE p.order_id = r.order_id
   AND r.rn > 1;

-- 3. Enforce it.
CREATE UNIQUE INDEX IF NOT EXISTS ux_payment_order_one_pending_tier
    ON historical_schema.payment_order (uid)
 WHERE status = 'PENDING'
   AND order_type = 'TIER_SUBSCRIPTION';
