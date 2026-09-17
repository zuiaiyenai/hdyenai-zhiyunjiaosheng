package com.a09.tts.auth;

import com.a09.tts.TtsApplication;
import com.a09.tts.api.AuthenticationException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@EnabledIfEnvironmentVariable(named = "MYSQL_INTEGRATION_URL", matches = "jdbc:mysql:.*")
class RefreshTokenMySqlIntegrationTest {

    @TempDir
    Path tempDir;

    @Test
    void rotationReplayAndLoginFamiliesAreIsolated() {
        withCleanDatabase(context -> {
            AuthenticationService authentication = context.getBean(AuthenticationService.class);
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            authentication.register(new RegisterRequest("family_user", "FamilyPassword123"));
            AuthenticationService.TokenPair firstSession = authentication.login(
                    new LoginRequest("family_user", "FamilyPassword123"), "127.0.0.1");
            AuthenticationService.TokenPair secondSession = authentication.login(
                    new LoginRequest("family_user", "FamilyPassword123"), "127.0.0.1");

            AuthenticationService.TokenPair replacement = authentication.refresh(
                    firstSession.rawRefreshToken());
            String firstFamily = familyId(jdbc, firstSession.refreshTokenId());
            assertEquals(firstFamily, familyId(jdbc, replacement.refreshTokenId()));
            assertNotEquals(firstFamily, familyId(jdbc, secondSession.refreshTokenId()));
            assertNotNull(jdbc.queryForObject(
                    "SELECT revoked_at FROM refresh_token WHERE token_id = ?",
                    java.sql.Timestamp.class, firstSession.refreshTokenId()));
            assertEquals(replacement.refreshTokenId(), jdbc.queryForObject(
                    "SELECT replaced_by_token_id FROM refresh_token WHERE token_id = ?",
                    String.class, firstSession.refreshTokenId()));
            RefreshTokenRecord mapped = context.getBean(RefreshTokenStore.class)
                    .findByHash(hash(firstSession.rawRefreshToken())).orElseThrow();
            assertEquals(firstFamily, mapped.getFamilyId());
            assertEquals(replacement.refreshTokenId(), mapped.getReplacedByTokenId());
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM refresh_token WHERE token_id = ? AND expires_at > NOW()",
                    Integer.class, firstSession.refreshTokenId()));
            org.junit.jupiter.api.Assertions.assertTrue(mapped.getExpiresAt().isAfter(Instant.now()));
            assertThrows(AuthenticationException.class,
                    () -> authentication.refresh(firstSession.rawRefreshToken()));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM refresh_token WHERE family_id = ? AND revoked_at IS NULL",
                    Integer.class, firstFamily));
            assertThrows(AuthenticationException.class,
                    () -> authentication.refresh(replacement.rawRefreshToken()));
            AuthenticationService.TokenPair secondReplacement = authentication.refresh(
                    secondSession.rawRefreshToken());
            assertNotNull(secondReplacement.rawRefreshToken());
        });
    }

    @Test
    void concurrentRefreshCreatesAtMostOneBranchAndReplayRevokesIt() {
        withCleanDatabase(context -> {
            AuthenticationService authentication = context.getBean(AuthenticationService.class);
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            authentication.register(new RegisterRequest("concurrent_user", "ConcurrentPassword123"));
            AuthenticationService.TokenPair original = authentication.login(
                    new LoginRequest("concurrent_user", "ConcurrentPassword123"), "127.0.0.1");
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);

            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                Future<RefreshAttempt> first = executor.submit(
                        () -> refresh(authentication, original.rawRefreshToken(), ready, start));
                Future<RefreshAttempt> second = executor.submit(
                        () -> refresh(authentication, original.rawRefreshToken(), ready, start));
                ready.await();
                start.countDown();
                List<RefreshAttempt> attempts = List.of(first.get(), second.get());

                assertEquals(1, attempts.stream().filter(RefreshAttempt::succeeded).count());
                assertEquals(1, attempts.stream().filter(attempt -> !attempt.succeeded()).count());
                AuthenticationService.TokenPair replacement = attempts.stream()
                        .filter(RefreshAttempt::succeeded)
                        .map(RefreshAttempt::pair)
                        .findFirst().orElseThrow();
                assertThrows(AuthenticationException.class,
                        () -> authentication.refresh(replacement.rawRefreshToken()));
            } finally {
                executor.shutdownNow();
            }

            String family = familyId(jdbc, original.refreshTokenId());
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM refresh_token " +
                            "WHERE family_id = ? AND replaced_by_token_id IS NOT NULL",
                    Integer.class, family));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM refresh_token WHERE family_id = ? AND revoked_at IS NULL",
                    Integer.class, family));
        });
    }

    @Test
    void failedReplacementInsertRollsBackOriginalConsumption() {
        withCleanDatabase(context -> {
            AuthenticationService authentication = context.getBean(AuthenticationService.class);
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            authentication.register(new RegisterRequest("rollback_user", "RollbackPassword123"));
            AuthenticationService.TokenPair original = authentication.login(
                    new LoginRequest("rollback_user", "RollbackPassword123"), "127.0.0.1");
            jdbc.execute("CREATE TRIGGER fail_refresh_insert BEFORE INSERT ON refresh_token " +
                    "FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'forced refresh insert failure'");
            try {
                assertThrows(DataAccessException.class,
                        () -> authentication.refresh(original.rawRefreshToken()));
            } finally {
                jdbc.execute("DROP TRIGGER IF EXISTS fail_refresh_insert");
            }

            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM refresh_token WHERE token_id = ? AND revoked_at IS NULL " +
                            "AND replaced_by_token_id IS NULL",
                    Integer.class, original.refreshTokenId()));
            assertNotNull(authentication.refresh(original.rawRefreshToken()).rawRefreshToken());
        });
    }

    private RefreshAttempt refresh(AuthenticationService service, String token,
                                   CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            return new RefreshAttempt(service.refresh(token), null);
        } catch (AuthenticationException exception) {
            return new RefreshAttempt(null, exception);
        }
    }

    private String familyId(JdbcTemplate jdbc, String tokenId) {
        return jdbc.queryForObject(
                "SELECT family_id FROM refresh_token WHERE token_id = ?", String.class, tokenId);
    }

    private String hash(String token) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.UTF_8)));
    }

    private void withCleanDatabase(DatabaseAssertion assertion) {
        String url = requiredEnvironment("MYSQL_INTEGRATION_URL");
        String username = requiredEnvironment("MYSQL_INTEGRATION_USERNAME");
        String password = System.getenv().getOrDefault("MYSQL_INTEGRATION_PASSWORD", "");
        requireDedicatedVerificationSchema(url);
        Flyway cleaner = Flyway.configure().dataSource(url, username, password)
                .cleanDisabled(false).load();
        cleaner.clean();
        try (ConfigurableApplicationContext context = start(url, username, password)) {
            assertion.run(context);
        } catch (Exception exception) {
            throw new RuntimeException(exception);
        } finally {
            cleaner.clean();
        }
    }

    private ConfigurableApplicationContext start(String url, String username, String password) {
        return new SpringApplicationBuilder(TtsApplication.class)
                .run(
                        "--spring.profiles.active=local",
                        "--spring.autoconfigure.exclude=",
                        "--server.port=0",
                        "--management.server.port=0",
                        "--spring.datasource.url=" + url,
                        "--spring.datasource.username=" + username,
                        "--spring.datasource.password=" + password,
                        "--spring.flyway.baseline-on-migrate=false",
                        "--spring.flyway.validate-on-migrate=true",
                        "--mybatis.configuration.map-underscore-to-camel-case=true",
                        "--app.redis.enabled=false",
                        "--app.storage.provider=local",
                        "--app.storage.local-root=" + tempDir.resolve("objects"),
                        "--app.upload-dir=" + tempDir.resolve("voices"),
                        "--jwt.secret=refresh-test-secret-that-is-at-least-32-characters",
                        "--jwt.refresh-token-expiration-seconds=604800",
                        "--security.auth.enabled=false");
    }

    private String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " must be configured");
        }
        return value;
    }

    private void requireDedicatedVerificationSchema(String url) {
        String withoutQuery = url.replaceFirst("\\?.*$", "");
        String schema = withoutQuery.substring(withoutQuery.lastIndexOf('/') + 1);
        if (!schema.matches("tts_phase2_verify_[a-zA-Z0-9_]+")) {
            throw new IllegalArgumentException(
                    "MYSQL_INTEGRATION_URL must target a dedicated tts_phase2_verify_* schema");
        }
    }

    private record RefreshAttempt(AuthenticationService.TokenPair pair,
                                  AuthenticationException failure) {
        private boolean succeeded() {
            return pair != null;
        }
    }

    @FunctionalInterface
    private interface DatabaseAssertion {
        void run(ConfigurableApplicationContext context) throws Exception;
    }
}
