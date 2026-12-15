-- V13 created the canonical NOT NULL columns. Restore any pre-existing values before serving traffic.
-- Unknown or disabled states are preserved, never silently converted to ACTIVE.

SET @has_legacy = EXISTS (
    SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'user' AND column_name = 'legacy_v12_role'
);
SET @copy = IF(@has_legacy,
    'UPDATE `user` SET role = legacy_v12_role WHERE legacy_v12_role IS NOT NULL', 'DO 0');
PREPARE restore_flag FROM @copy;
EXECUTE restore_flag;
DEALLOCATE PREPARE restore_flag;
SET @finish = IF(@has_legacy, 'ALTER TABLE `user` DROP COLUMN legacy_v12_role', 'DO 0');
PREPARE finish_flag FROM @finish;
EXECUTE finish_flag;
DEALLOCATE PREPARE finish_flag;

SET @has_legacy = EXISTS (
    SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'user' AND column_name = 'legacy_v12_status'
);
SET @copy = IF(@has_legacy,
    'UPDATE `user` SET status = legacy_v12_status WHERE legacy_v12_status IS NOT NULL', 'DO 0');
PREPARE restore_flag FROM @copy;
EXECUTE restore_flag;
DEALLOCATE PREPARE restore_flag;
SET @finish = IF(@has_legacy, 'ALTER TABLE `user` DROP COLUMN legacy_v12_status', 'DO 0');
PREPARE finish_flag FROM @finish;
EXECUTE finish_flag;
DEALLOCATE PREPARE finish_flag;
