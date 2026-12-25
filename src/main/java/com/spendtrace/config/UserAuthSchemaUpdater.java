package com.spendtrace.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Ensures existing users tables allow nullable passwords and include Google OAuth identity columns.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserAuthSchemaUpdater {

    private final JdbcTemplate jdbcTemplate;

    @PostConstruct
    public void ensureGoogleOAuthColumns() {
        try {
            jdbcTemplate.execute("ALTER TABLE users ALTER COLUMN password DROP NOT NULL");
            jdbcTemplate.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS google_sub VARCHAR(255)");
            jdbcTemplate.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_url VARCHAR(512)");
            jdbcTemplate.execute("""
                    CREATE UNIQUE INDEX IF NOT EXISTS ux_users_google_sub
                        ON users (google_sub)
                        WHERE google_sub IS NOT NULL
                    """);
        } catch (Exception e) {
            log.warn("Could not verify Google OAuth columns on users table: {}", e.getMessage());
        }
    }
}
