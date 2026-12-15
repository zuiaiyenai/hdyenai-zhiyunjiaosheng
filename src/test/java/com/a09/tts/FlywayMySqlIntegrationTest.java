package com.a09.tts;

import com.a09.tts.auth.CurrentUser;
import com.a09.tts.auth.AuthenticationService;
import com.a09.tts.auth.AuthenticationService.TokenPair;
import com.a09.tts.auth.LoginRequest;
import com.a09.tts.auth.RegisterRequest;
import com.a09.tts.auth.Role;
import com.a09.tts.pojo.Voice;
import com.a09.tts.service.SpeakingPracticeService;
import com.a09.tts.service.UserService;
import com.a09.tts.service.VoiceService;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import static org.junit.jupiter.api.Assertions.assertThrows;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "MYSQL_INTEGRATION_URL", matches = "jdbc:mysql:.*")
class FlywayMySqlIntegrationTest {

    @TempDir
    Path tempDir;

    @Test
    void emptyMysqlSchemaStartsTwiceAndSupportsCoreDatabaseFlows() throws Exception {
        String url = requiredEnvironment("MYSQL_INTEGRATION_URL");
        String username = requiredEnvironment("MYSQL_INTEGRATION_USERNAME");
        String password = System.getenv().getOrDefault("MYSQL_INTEGRATION_PASSWORD", "");
        requireDedicatedVerificationSchema(url);

        Flyway verifier = Flyway.configure()
                .dataSource(url, username, password)
                .cleanDisabled(false)
                .load();
        verifier.clean();

        int voiceId;
        try {
            try (ConfigurableApplicationContext first = start(url, username, password)) {
                JdbcTemplate jdbc = first.getBean(JdbcTemplate.class);
                assertEquals(3, jdbc.queryForObject(
                        "SELECT COUNT(*) FROM information_schema.tables "
                                + "WHERE table_schema = DATABASE() "
                                + "AND table_name IN ('user', 'voice', 'speaking_history')",
                        Integer.class));
                com.a09.tts.MigrationAssertions.assertComplete(jdbc);
                assertEquals(1, jdbc.queryForObject(
                        "SELECT COUNT(*) FROM information_schema.columns "
                                + "WHERE table_schema = DATABASE() "
                                + "AND table_name = 'user' AND column_name = 'phone'",
                        Integer.class));

                AuthenticationService authentication = first.getBean(AuthenticationService.class);
                var registration = authentication.register(
                        new RegisterRequest("phase2_user", "Phase2Password123"));
                assertEquals(Role.USER, registration.role());
                TokenPair login = authentication.login(
                        new LoginRequest("phase2_user", "Phase2Password123"), "127.0.0.1");
                assertNotNull(login.response().accessToken());
                assertEquals(1, jdbc.queryForObject(
                        "SELECT COUNT(*) FROM refresh_token WHERE token_hash <> ?",
                        Integer.class, login.rawRefreshToken()));
                CurrentUser currentUser = new CurrentUser(
                        registration.userId(), registration.username(), registration.role());

                VoiceService voiceService = first.getBean(VoiceService.class);
                Voice voice = voiceService.upload(
                        "Phase 2 voice", "integration", false, currentUser,
                        new MockMultipartFile("file", "voice.wav", "audio/wav", TestMediaFiles.wav()));
                assertNotNull(voice.getVoiceId());
                assertFalse(Path.of(voice.getFilePath()).isAbsolute());
                assertNotNull(voice.getObjectKey());
                assertEquals("local", voice.getStorageProvider());
                assertEquals("local", voice.getStorageBucket());
                assertEquals((long) TestMediaFiles.wav().length, voice.getFileSize());
                assertNotNull(voice.getChecksumSha256());
                voiceId = voice.getVoiceId();
                assertEquals(voiceId, voiceService.findVisibleVoices(
                        currentUser, 0, 21).get(0).getVoiceId());
                assertEquals(voiceId, voiceService.findVisibleVoiceByName(
                        "Phase 2", currentUser, 0, 21).get(0).getVoiceId());

                jdbc.update("UPDATE user SET role = 'ADMIN' WHERE user_id = ?", registration.userId());
                TokenPair refreshed = authentication.refresh(login.rawRefreshToken());
                assertEquals(Role.ADMIN, first.getBean(com.a09.tts.util.JwtUtil.class)
                        .parseAccessToken(refreshed.response().accessToken()).role());
                authentication.logout(refreshed.rawRefreshToken());
                org.junit.jupiter.api.Assertions.assertThrows(
                        com.a09.tts.api.AuthenticationException.class,
                        () -> authentication.refresh(refreshed.rawRefreshToken()));

                assertEquals(1, jdbc.update(
                        "INSERT INTO speaking_history "
                                + "(session_id, username, reference_text, user_text, fluency_score, "
                                + "pronunciation_score, accuracy_score, correctness_rate, mistakes, feedback, mode, language) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        "phase2-session", "phase2_user", "hello", "hello",
                        100, 100, 100, 100, "", "ok", "standard", "en"));
                Object history = first.getBean(SpeakingPracticeService.class)
                        .getHistory(null, "phase2_user", 0, 20).getBody();
                assertTrue(history instanceof java.util.Map<?, ?>);
                assertFalse((Boolean) ((java.util.Map<?, ?>) history).get("hasNext"));
            }

            try (ConfigurableApplicationContext second = start(url, username, password)) {
                UserService userService = second.getBean(UserService.class);
                VoiceService voiceService = second.getBean(VoiceService.class);
                JdbcTemplate jdbc = second.getBean(JdbcTemplate.class);

                assertTrue(userService.login("phase2_user", "Phase2Password123"));
                assertEquals(1, jdbc.queryForObject(
                        "SELECT COUNT(*) FROM voice WHERE voice_id = ?", Integer.class, voiceId));
                Voice restoredVoice = voiceService.findById(voiceId);
                assertNotNull(restoredVoice);
                assertEquals("local", restoredVoice.getStorageProvider());
                assertNotNull(restoredVoice.getObjectKey());
                assertEquals(1, jdbc.queryForObject(
                        "SELECT COUNT(*) FROM speaking_history WHERE session_id = 'phase2-session'",
                        Integer.class));
                com.a09.tts.MigrationAssertions.assertComplete(jdbc);
            }
        } finally {
            verifier.clean();
        }
    }

    @Test
    void refusesDriftedV13WithoutChangingItsHistory() throws Exception {
        String url = requiredEnvironment("MYSQL_INTEGRATION_URL");
        requireDedicatedVerificationSchema(url);
        String user = requiredEnvironment("MYSQL_INTEGRATION_USERNAME");
        String password = System.getenv().getOrDefault("MYSQL_INTEGRATION_PASSWORD", "");
        Flyway canonical = Flyway.configure().dataSource(url, user, password)
                .cleanDisabled(false).load();
        Path migrations = Files.createDirectory(tempDir.resolve("drift"));
        try (var files = Files.list(Path.of("src/main/resources/db/migration"))) {
            for (Path source : files.filter(f -> f.toString().endsWith(".sql")).toList()) {
                Files.copy(source, migrations.resolve(source.getFileName()));
            }
        }
        Files.writeString(migrations.resolve("V13__user_roles_and_refresh_tokens.sql"),
                "\n-- simulate drift in an isolated historical installation\n", StandardOpenOption.APPEND);
        canonical.clean();
        try {
            Flyway.configure().dataSource(url, user, password)
                    .locations("filesystem:" + migrations.toAbsolutePath())
                    .target(MigrationVersion.fromVersion("13")).load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(canonical.getConfiguration().getDataSource());
            String history = "SELECT version, checksum, success FROM flyway_schema_history ORDER BY installed_rank";
            var before = jdbc.queryForList(history);
            var result = canonical.validateWithResult();
            assertFalse(result.validationSuccessful);
            assertTrue(result.invalidMigrations.stream().anyMatch(m -> "13".equals(m.version)
                    && m.errorDetails.errorCode.toString().contains("CHECKSUM")));
            assertThrows(org.flywaydb.core.api.exception.FlywayValidateException.class, canonical::migrate);
            assertEquals(before, jdbc.queryForList(history));
        } finally {
            canonical.clean();
        }
    }

    @Test
    void legacyPermissionAndVoiceOwnerUpgradeToRoleAndUserId() {
        String url = requiredEnvironment("MYSQL_INTEGRATION_URL");
        String username = requiredEnvironment("MYSQL_INTEGRATION_USERNAME");
        String password = System.getenv().getOrDefault("MYSQL_INTEGRATION_PASSWORD", "");
        requireDedicatedVerificationSchema(url);
        Flyway cleaner = Flyway.configure().dataSource(url, username, password)
                .cleanDisabled(false).load();
        cleaner.clean();
        try {
            Flyway.configure().dataSource(url, username, password)
                    .target(MigrationVersion.fromVersion("12")).load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(
                    url, username, password));
            jdbc.execute("ALTER TABLE user ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'");
            jdbc.execute("ALTER TABLE user ADD COLUMN role VARCHAR(20) NULL");
            jdbc.update("INSERT INTO user(username,password,permission,role,status) VALUES (?,?,?,?,?)",
                    "legacy_disabled", "hash", true, "USER", "DISABLED");
            jdbc.update("INSERT INTO user(username, password, permission) VALUES (?, ?, ?)",
                    "legacy_user", "hash", false);
            jdbc.update("INSERT INTO user(username, password, permission) VALUES (?, ?, ?)",
                    "legacy_admin", "hash", true);
            jdbc.update("INSERT INTO voice(voice_name, file_path, public_visible, owner_username) " +
                            "VALUES (?, ?, ?, ?)", "legacy voice", "legacy.wav", false, "legacy_admin");

            Flyway.configure().dataSource(url, username, password).load().migrate();

            assertEquals("USER:DISABLED", jdbc.queryForObject(
                    "SELECT CONCAT(role, ':', status) FROM user WHERE username = 'legacy_disabled'", String.class));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() " +
                            "AND table_name = 'user' AND column_name IN ('legacy_v12_status','legacy_v12_role')", Integer.class));
            assertEquals("USER", jdbc.queryForObject(
                    "SELECT role FROM user WHERE username = 'legacy_user'", String.class));
            assertEquals("ADMIN", jdbc.queryForObject(
                    "SELECT role FROM user WHERE username = 'legacy_admin'", String.class));
            assertEquals(jdbc.queryForObject(
                            "SELECT user_id FROM user WHERE username = 'legacy_admin'", Integer.class),
                    jdbc.queryForObject("SELECT owner_user_id FROM voice WHERE voice_name = 'legacy voice'",
                            Integer.class));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() " +
                            "AND table_name = 'refresh_token'", Integer.class));
            com.a09.tts.MigrationAssertions.assertComplete(jdbc);
        } finally {
            cleaner.clean();
        }
    }

    @Test
    void v13RefreshTokensReceiveIsolatedFamilies() {
        String url = requiredEnvironment("MYSQL_INTEGRATION_URL");
        String username = requiredEnvironment("MYSQL_INTEGRATION_USERNAME");
        String password = System.getenv().getOrDefault("MYSQL_INTEGRATION_PASSWORD", "");
        requireDedicatedVerificationSchema(url);
        Flyway cleaner = Flyway.configure().dataSource(url, username, password)
                .cleanDisabled(false).load();
        cleaner.clean();
        try {
            Flyway.configure().dataSource(url, username, password)
                    .target(MigrationVersion.fromVersion("13")).load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(
                    url, username, password));
            jdbc.update("INSERT INTO user(username, password, permission) VALUES (?, ?, ?)",
                    "v13_user", "hash", false);
            Integer userId = jdbc.queryForObject(
                    "SELECT user_id FROM user WHERE username = 'v13_user'", Integer.class);
            assertEquals(-543191107, jdbc.queryForObject(
                    "SELECT checksum FROM flyway_schema_history WHERE version = '13' AND success = 1", Integer.class));
            String firstId = "11111111-1111-1111-1111-111111111111";
            String secondId = "22222222-2222-2222-2222-222222222222";
            jdbc.update("INSERT INTO refresh_token(token_id, user_id, token_hash, expires_at, created_at, " +
                            "revoked_at, replaced_by_token_id) VALUES (?, ?, ?, DATE_ADD(NOW(), INTERVAL 1 DAY), " +
                            "NOW(), NOW(), ?)",
                    firstId, userId, "a".repeat(64), secondId);
            jdbc.update("INSERT INTO refresh_token(token_id, user_id, token_hash, expires_at, created_at) " +
                            "VALUES (?, ?, ?, DATE_ADD(NOW(), INTERVAL 1 DAY), NOW())",
                    secondId, userId, "b".repeat(64));

            Flyway.configure().dataSource(url, username, password).load().migrate();

            assertEquals(firstId, jdbc.queryForObject(
                    "SELECT family_id FROM refresh_token WHERE token_id = ?", String.class, firstId));
            assertEquals(secondId, jdbc.queryForObject(
                    "SELECT family_id FROM refresh_token WHERE token_id = ?", String.class, secondId));
            assertEquals("NO", jdbc.queryForObject(
                    "SELECT IS_NULLABLE FROM information_schema.columns " +
                            "WHERE table_schema = DATABASE() AND table_name = 'refresh_token' " +
                            "AND column_name = 'family_id'", String.class));
            org.junit.jupiter.api.Assertions.assertFalse(jdbc.queryForObject(
                            "SELECT LOWER(EXTRA) FROM information_schema.columns " +
                                    "WHERE table_schema = DATABASE() AND table_name = 'refresh_token' " +
                                    "AND column_name = 'expires_at'", String.class)
                    .contains("on update"));
            com.a09.tts.MigrationAssertions.assertComplete(jdbc);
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
                        "--jwt.secret=phase2-test-secret-that-is-at-least-32-characters",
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
}
