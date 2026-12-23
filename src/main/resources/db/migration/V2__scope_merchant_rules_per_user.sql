-- Scope merchant_rules per user:
--   user_id IS NULL     => system / AI-generated rule shared across users
--   user_id IS NOT NULL => user-taught rule scoped to that user only

ALTER TABLE merchant_rules
    ADD COLUMN IF NOT EXISTS user_id BIGINT REFERENCES users(id);

DO $$
DECLARE
    constraint_name text;
BEGIN
    FOR constraint_name IN
        SELECT c.conname
        FROM pg_constraint c
        JOIN pg_class t ON c.conrelid = t.oid
        JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = ANY(c.conkey)
        WHERE t.relname = 'merchant_rules'
          AND c.contype = 'u'
          AND array_length(c.conkey, 1) = 1
          AND a.attname = 'raw_pattern'
    LOOP
        EXECUTE format('ALTER TABLE merchant_rules DROP CONSTRAINT %I', constraint_name);
    END LOOP;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS ux_merchant_rules_system_pattern
    ON merchant_rules (raw_pattern)
    WHERE user_id IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS ux_merchant_rules_user_pattern
    ON merchant_rules (user_id, raw_pattern)
    WHERE user_id IS NOT NULL;
