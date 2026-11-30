-- pin_type (ALLIED_FORCE / ENEMY_FORCE) was never set by any code path; the FE does not use it.
ALTER TABLE historical_schema.map_pin DROP COLUMN IF EXISTS pin_type;
