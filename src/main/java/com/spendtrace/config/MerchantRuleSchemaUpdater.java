package com.spendtrace.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Ensures legacy single-column unique constraints on merchant_rules.raw_pattern are dropped
 * and replaced with partial unique indexes scoped by nullable user_id.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MerchantRuleSchemaUpdater {

    private final JdbcTemplate jdbcTemplate;

    @PostConstruct
    public void ensureUserScopedMerchantRuleIndexes() {
        try {
            jdbcTemplate.execute("""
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
                    """);
            jdbcTemplate.execute("""
                    CREATE UNIQUE INDEX IF NOT EXISTS ux_merchant_rules_system_pattern
                        ON merchant_rules (raw_pattern)
                        WHERE user_id IS NULL
                    """);
            jdbcTemplate.execute("""
                    CREATE UNIQUE INDEX IF NOT EXISTS ux_merchant_rules_user_pattern
                        ON merchant_rules (user_id, raw_pattern)
                        WHERE user_id IS NOT NULL
                    """);
        } catch (Exception e) {
            log.warn("Could not verify user-scoped merchant_rules indexes: {}", e.getMessage());
        }
    }
}
