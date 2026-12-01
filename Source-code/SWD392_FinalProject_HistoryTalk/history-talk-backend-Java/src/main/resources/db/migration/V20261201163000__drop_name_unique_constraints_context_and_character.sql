-- =========================================================================
-- Flyway V20261201163000: Drop unique constraints and unique indexes on `name`
-- for `historical_context` and `character`.
-- Allows local school content to reuse global names and avoids cross-tenant
-- collisions across schools / CLASS_ONLY teachers.
-- =========================================================================

ALTER TABLE historical_schema.historical_context
    DROP CONSTRAINT IF EXISTS historical_context_name_key;

ALTER TABLE historical_schema."character"
    DROP CONSTRAINT IF EXISTS character_name_key;

DO $$
DECLARE
    rec RECORD;
BEGIN
    -- Drop any remaining single-column UNIQUE constraints on `name`
    FOR rec IN
        SELECT n.nspname AS schema_name,
               t.relname AS table_name,
               c.conname AS constraint_name
        FROM pg_constraint c
        JOIN pg_class t ON t.oid = c.conrelid
        JOIN pg_namespace n ON n.oid = t.relnamespace
        WHERE n.nspname = 'historical_schema'
          AND t.relname IN ('historical_context', 'character')
          AND c.contype = 'u'
          AND array_length(c.conkey, 1) = 1
          AND EXISTS (
              SELECT 1
              FROM pg_attribute a
              WHERE a.attrelid = t.oid
                AND a.attnum = c.conkey[1]
                AND a.attname = 'name'
          )
    LOOP
        EXECUTE format(
            'ALTER TABLE %I.%I DROP CONSTRAINT IF EXISTS %I',
            rec.schema_name, rec.table_name, rec.constraint_name
        );
    END LOOP;

    -- Drop any standalone UNIQUE indexes (not backing a PK or constraint) on `name` / `lower(name)`
    FOR rec IN
        SELECT n.nspname AS schema_name,
               i.relname AS index_name
        FROM pg_index ix
        JOIN pg_class i ON i.oid = ix.indexrelid
        JOIN pg_class t ON t.oid = ix.indrelid
        JOIN pg_namespace n ON n.oid = t.relnamespace
        WHERE n.nspname = 'historical_schema'
          AND t.relname IN ('historical_context', 'character')
          AND ix.indisunique = TRUE
          AND ix.indisprimary = FALSE
          AND NOT EXISTS (
              SELECT 1 FROM pg_constraint c WHERE c.conindid = ix.indexrelid
          )
          AND (
              (
                  ix.indnkeyatts = 1
                  AND EXISTS (
                      SELECT 1
                      FROM pg_attribute a
                      WHERE a.attrelid = t.oid
                        AND a.attnum = ix.indkey[0]
                        AND a.attname = 'name'
                  )
              )
              OR pg_get_indexdef(ix.indexrelid) ~* '\(\s*(lower\(\s*\(?"?name"?\)?(::text)?\s*\)|"?name"?)\s*\)'
          )
    LOOP
        EXECUTE format(
            'DROP INDEX IF EXISTS %I.%I',
            rec.schema_name, rec.index_name
        );
    END LOOP;
END $$;
