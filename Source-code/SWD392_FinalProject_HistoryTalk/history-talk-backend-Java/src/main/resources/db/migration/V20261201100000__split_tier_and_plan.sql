-- Split tier into tier (level/benefits) and tier_plan (duration/price).
-- Old model: one tier row per (title, duration), e.g. 'plus' 1 month and 'plus' 12 months.
-- New model: one tier row per level (FREE/PLUS/PRO...) and one tier_plan row per purchasable duration.
-- Old tier ids are kept as plan ids so existing orders/subscriptions map 1:1.

-- 1. tier: code + level, limited_token becomes daily_token, amount/no_month turn nullable (kept for rollback only).
ALTER TABLE historical_schema.tier
    ADD COLUMN IF NOT EXISTS code  VARCHAR(30),
    ADD COLUMN IF NOT EXISTS level INTEGER;
ALTER TABLE historical_schema.tier RENAME COLUMN limited_token TO daily_token;
ALTER TABLE historical_schema.tier ALTER COLUMN amount   DROP NOT NULL;
ALTER TABLE historical_schema.tier ALTER COLUMN no_month DROP NOT NULL;

-- 2. tier_plan: purchasable duration/price of a tier.
CREATE TABLE IF NOT EXISTS historical_schema.tier_plan (
    plan_id         UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    tier_id         UUID         NOT NULL,
    duration_months INT          NOT NULL CHECK (duration_months > 0),
    price           INT          NOT NULL CHECK (price > 0),
    label           VARCHAR(100),
    display_order   INT          NOT NULL DEFAULT 0,
    is_active       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP    NOT NULL DEFAULT (now() AT TIME ZONE 'UTC'),
    updated_at      TIMESTAMP,
    deleted_at      TIMESTAMP,
    CONSTRAINT fk_tier_plan_tier FOREIGN KEY (tier_id)
        REFERENCES historical_schema.tier (tier_id)
);

-- 3. Canonical tier per lower(title): live rows first, then the shortest duration, then the oldest.
--    The temp table maps EVERY old tier row (canonical or not) to its canonical tier.
CREATE TEMP TABLE tier_canon (old_tier_id UUID PRIMARY KEY, canon_tier_id UUID NOT NULL) ON COMMIT DROP;

INSERT INTO tier_canon (old_tier_id, canon_tier_id)
SELECT t.tier_id, c.tier_id
  FROM historical_schema.tier t
  JOIN (
        SELECT DISTINCT ON (lower(title)) lower(title) AS ltitle, tier_id
          FROM historical_schema.tier
         ORDER BY lower(title), (deleted_at IS NOT NULL), no_month, created_at, tier_id
       ) c ON c.ltitle = lower(t.title);

-- 4. One plan per priced tier row; plan_id = old tier_id so references can be re-pointed by id.
INSERT INTO historical_schema.tier_plan
    (plan_id, tier_id, duration_months, price, label, display_order, is_active, created_at, deleted_at)
SELECT t.tier_id, tc.canon_tier_id, t.no_month, t.amount, NULL, t.no_month, t.is_active, t.created_at, t.deleted_at
  FROM historical_schema.tier t
  JOIN tier_canon tc ON tc.old_tier_id = t.tier_id
 WHERE t.amount > 0
   AND t.no_month > 0;

-- 4b. Two live plans of the same duration under one tier: keep the oldest, soft-delete the rest.
UPDATE historical_schema.tier_plan p
   SET deleted_at = (now() AT TIME ZONE 'UTC'), is_active = FALSE
  FROM (
        SELECT plan_id,
               ROW_NUMBER() OVER (PARTITION BY tier_id, duration_months ORDER BY created_at, plan_id) AS rn
          FROM historical_schema.tier_plan
         WHERE deleted_at IS NULL
       ) d
 WHERE p.plan_id = d.plan_id
   AND d.rn > 1;

-- 5. Canonical tiers get code + level (FREE/PLUS/PRO = 0/1/2, others 100+ by price); the rest are retired.
UPDATE historical_schema.tier t
   SET code = upper(t.title),
       level = CASE upper(t.title) WHEN 'FREE' THEN 0 WHEN 'PLUS' THEN 1 WHEN 'PRO' THEN 2 END
  FROM tier_canon tc
 WHERE tc.old_tier_id = t.tier_id
   AND tc.canon_tier_id = t.tier_id
   AND upper(t.title) IN ('FREE', 'PLUS', 'PRO');

UPDATE historical_schema.tier t
   SET code = upper(t.title),
       level = 100 + r.rn
  FROM (
        SELECT t2.tier_id,
               ROW_NUMBER() OVER (ORDER BY t2.amount, t2.created_at, t2.tier_id) AS rn
          FROM historical_schema.tier t2
          JOIN tier_canon tc ON tc.old_tier_id = t2.tier_id AND tc.canon_tier_id = t2.tier_id
         WHERE upper(t2.title) NOT IN ('FREE', 'PLUS', 'PRO')
       ) r
 WHERE t.tier_id = r.tier_id;

-- 5b. A canonical tier stays active while any live row of its group was active (a disabled plan must not hide the tier).
--     Runs before the retire step below, which flips the non-canonical rows to inactive.
UPDATE historical_schema.tier t
   SET is_active = TRUE
 WHERE t.deleted_at IS NULL
   AND EXISTS (
        SELECT 1
          FROM tier_canon tc
          JOIN historical_schema.tier o ON o.tier_id = tc.old_tier_id
         WHERE tc.canon_tier_id = t.tier_id
           AND o.deleted_at IS NULL
           AND o.is_active
       );

UPDATE historical_schema.tier t
   SET code = NULL,
       level = 0,
       is_active = FALSE,
       deleted_at = COALESCE(t.deleted_at, (now() AT TIME ZONE 'UTC'))
  FROM tier_canon tc
 WHERE tc.old_tier_id = t.tier_id
   AND tc.canon_tier_id <> t.tier_id;

-- 6. payment_order: link to the plan, then point tier_id at the canonical tier.
ALTER TABLE historical_schema.payment_order
    ADD COLUMN IF NOT EXISTS plan_id UUID;
ALTER TABLE historical_schema.payment_order
    ADD CONSTRAINT fk_payment_order_plan FOREIGN KEY (plan_id)
    REFERENCES historical_schema.tier_plan (plan_id);

UPDATE historical_schema.payment_order po
   SET plan_id = po.tier_id
 WHERE po.tier_id IS NOT NULL
   AND EXISTS (SELECT 1 FROM historical_schema.tier_plan p WHERE p.plan_id = po.tier_id);

UPDATE historical_schema.payment_order po
   SET tier_id = tc.canon_tier_id
  FROM tier_canon tc
 WHERE tc.old_tier_id = po.tier_id;

-- 7. user_tier: plan link, end bookkeeping, canonical tier, open-ended free rows.
ALTER TABLE historical_schema.user_tier
    ADD COLUMN IF NOT EXISTS plan_id        UUID,
    ADD COLUMN IF NOT EXISTS ended_at       TIMESTAMP,
    ADD COLUMN IF NOT EXISTS ended_reason   VARCHAR(20),
    ADD COLUMN IF NOT EXISTS replaced_by_id UUID;
ALTER TABLE historical_schema.user_tier
    ADD CONSTRAINT fk_user_tier_plan FOREIGN KEY (plan_id)
    REFERENCES historical_schema.tier_plan (plan_id);
ALTER TABLE historical_schema.user_tier
    ADD CONSTRAINT fk_user_tier_replaced_by FOREIGN KEY (replaced_by_id)
    REFERENCES historical_schema.user_tier (id);

UPDATE historical_schema.user_tier ut
   SET plan_id = ut.tier_id
 WHERE EXISTS (SELECT 1 FROM historical_schema.tier_plan p WHERE p.plan_id = ut.tier_id);

UPDATE historical_schema.user_tier ut
   SET tier_id = tc.canon_tier_id
  FROM tier_canon tc
 WHERE tc.old_tier_id = ut.tier_id;

ALTER TABLE historical_schema.user_tier ALTER COLUMN end_time DROP NOT NULL;

-- Free subscriptions never expire.
UPDATE historical_schema.user_tier ut
   SET end_time = NULL
  FROM historical_schema.tier t
 WHERE t.tier_id = ut.tier_id
   AND t.code = 'FREE';

-- Subscriptions replaced by a mid-period upgrade: the upgrade order points at the old row,
-- the new row is the user_tier created for that order.
UPDATE historical_schema.user_tier old_ut
   SET ended_reason   = 'REPLACED',
       ended_at       = old_ut.end_time,
       replaced_by_id = new_ut.id
  FROM historical_schema.payment_order po
  JOIN historical_schema.user_tier new_ut ON new_ut.payment_order_id = po.order_id
 WHERE po.upgrade_from_user_tier_id = old_ut.id
   AND new_ut.id <> old_ut.id;

-- 8. Constraints: unique live code / level / (tier, duration); level and code mandatory for live tiers.
CREATE UNIQUE INDEX IF NOT EXISTS ux_tier_code_live
    ON historical_schema.tier (code) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS ux_tier_level_live
    ON historical_schema.tier (level) WHERE deleted_at IS NULL;
ALTER TABLE historical_schema.tier ALTER COLUMN level SET NOT NULL;
ALTER TABLE historical_schema.tier
    ADD CONSTRAINT ck_tier_code_required CHECK (deleted_at IS NOT NULL OR code IS NOT NULL);
CREATE UNIQUE INDEX IF NOT EXISTS ux_tier_plan_tier_duration_live
    ON historical_schema.tier_plan (tier_id, duration_months) WHERE deleted_at IS NULL;
