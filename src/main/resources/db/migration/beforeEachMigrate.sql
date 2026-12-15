-- Some V12 installations already have account flags. V13 must remain byte-for-byte unchanged.
-- Under Flyway's migration lock, move the old columns aside only on the V12 -> V13 boundary.
SET @bridge_v12 = EXISTS (SELECT 1 FROM flyway_schema_history WHERE version = '12' AND success = 1)
    AND NOT EXISTS (SELECT 1 FROM flyway_schema_history WHERE version = '13');

SET @bridge_sql = IF(@bridge_v12 AND EXISTS (
    SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'user' AND column_name = 'role'
), 'ALTER TABLE `user` RENAME COLUMN role TO legacy_v12_role', 'DO 0');
PREPARE bridge FROM @bridge_sql;
EXECUTE bridge;
DEALLOCATE PREPARE bridge;

SET @bridge_sql = IF(@bridge_v12 AND EXISTS (
    SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'user' AND column_name = 'status'
), 'ALTER TABLE `user` RENAME COLUMN status TO legacy_v12_status', 'DO 0');
PREPARE bridge FROM @bridge_sql;
EXECUTE bridge;
DEALLOCATE PREPARE bridge;
