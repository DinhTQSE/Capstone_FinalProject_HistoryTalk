-- Follow-up to the tier/tier_plan split: keep the daily tokens a user bought and add bonus days to orders.

-- 1. user_tier.daily_token: purchase-time daily token of a paid row (null for FREE rows, which read the FREE tier).
--    Later edits of tier.daily_token must not change what existing paid rows give per day.
ALTER TABLE historical_schema.user_tier
    ADD COLUMN IF NOT EXISTS daily_token INTEGER;

UPDATE historical_schema.user_tier ut
   SET daily_token = t.daily_token
  FROM historical_schema.tier t
 WHERE t.tier_id = ut.tier_id
   AND t.level > 0
   AND ut.daily_token IS NULL;

-- 2. payment_order.bonus_days: extra days added to the end of the purchased period (credit for an upgrade).
ALTER TABLE historical_schema.payment_order
    ADD COLUMN IF NOT EXISTS bonus_days INTEGER NOT NULL DEFAULT 0;
