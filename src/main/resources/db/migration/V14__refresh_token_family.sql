ALTER TABLE refresh_token
    ADD COLUMN family_id CHAR(36) NULL AFTER user_id;

-- MySQL 5.7 may implicitly add ON UPDATE CURRENT_TIMESTAMP to the first
-- TIMESTAMP column when explicit_defaults_for_timestamp is disabled. Refresh
-- token updates must never shorten expires_at, so make the default explicit.
ALTER TABLE refresh_token
    MODIFY COLUMN expires_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6);

UPDATE refresh_token
SET family_id = token_id
WHERE family_id IS NULL;

ALTER TABLE refresh_token
    MODIFY COLUMN family_id CHAR(36) NOT NULL;

CREATE INDEX idx_refresh_token_family_active
    ON refresh_token (family_id, revoked_at);
