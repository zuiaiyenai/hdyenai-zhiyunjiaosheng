SET @v13_add_role_sql = (
    SELECT IF(
        COUNT(*) = 0,
        'ALTER TABLE `user` ADD COLUMN role VARCHAR(20) NULL AFTER permission',
        'SELECT 1'
    )
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'user'
      AND column_name = 'role'
);
PREPARE v13_statement FROM @v13_add_role_sql;
EXECUTE v13_statement;
DEALLOCATE PREPARE v13_statement;

SET @v13_add_status_sql = (
    SELECT IF(
        COUNT(*) = 0,
        'ALTER TABLE `user` ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT ''ACTIVE'' AFTER role',
        'SELECT 1'
    )
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'user'
      AND column_name = 'status'
);
PREPARE v13_statement FROM @v13_add_status_sql;
EXECUTE v13_statement;
DEALLOCATE PREPARE v13_statement;

UPDATE `user`
SET role = CASE WHEN permission = TRUE THEN 'ADMIN' ELSE 'USER' END
WHERE role IS NULL;

UPDATE `user`
SET status = 'ACTIVE'
WHERE status IS NULL;

ALTER TABLE `user`
    MODIFY COLUMN role VARCHAR(20) NOT NULL DEFAULT 'USER',
    MODIFY COLUMN status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE';

ALTER TABLE voice
    ADD COLUMN owner_user_id INT NULL AFTER owner_username,
    ADD INDEX idx_voice_owner_user_id (owner_user_id),
    ADD CONSTRAINT fk_voice_owner_user
        FOREIGN KEY (owner_user_id) REFERENCES `user` (user_id)
        ON DELETE SET NULL;

UPDATE voice v
JOIN `user` u ON u.username = v.owner_username
SET v.owner_user_id = u.user_id
WHERE v.owner_user_id IS NULL;

CREATE TABLE refresh_token (
    token_id CHAR(36) NOT NULL,
    user_id INT NOT NULL,
    token_hash CHAR(64) NOT NULL,
    expires_at TIMESTAMP(6) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    revoked_at TIMESTAMP(6) NULL,
    replaced_by_token_id CHAR(36) NULL,
    PRIMARY KEY (token_id),
    CONSTRAINT uk_refresh_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_token_user
        FOREIGN KEY (user_id) REFERENCES `user` (user_id)
        ON DELETE CASCADE,
    INDEX idx_refresh_token_user (user_id),
    INDEX idx_refresh_token_expiry (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
