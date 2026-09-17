package com.a09.tts;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrontendAuthArchitectureTest {
    @Test
    void vueFrontendUsesMemoryAccessTokenAndSingleFlightCookieRefresh() throws Exception {
        String api = Files.readString(Path.of("vs/src/services/api.js"));

        assertFalse(api.contains("localStorage"));
        assertFalse(api.contains("sessionStorage"));
        assertTrue(api.contains("credentials: 'include'"));
        assertTrue(api.contains("let refreshPromise = null"));
        assertTrue(api.contains("problem.errorCode === 'TOKEN_EXPIRED'"));
        assertTrue(api.contains("fetchApi(path, options, false)"));
        assertTrue(api.contains("clearConnection()"));
    }
}
