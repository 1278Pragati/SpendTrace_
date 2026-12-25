-- Transition users table to support Google OAuth sign-in without requiring a password.

ALTER TABLE users
    ALTER COLUMN password DROP NOT NULL;

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS google_sub VARCHAR(255);

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS avatar_url VARCHAR(512);

CREATE UNIQUE INDEX IF NOT EXISTS ux_users_google_sub
    ON users (google_sub)
    WHERE google_sub IS NOT NULL;
