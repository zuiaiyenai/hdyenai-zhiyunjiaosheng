package com.a09.tts.auth;

import java.time.Instant;
import java.util.Optional;

public interface RefreshTokenStore {
    void save(RefreshTokenRecord token);
    Optional<RefreshTokenRecord> findByHash(String tokenHash);
    Optional<RefreshTokenRecord> findByHashForUpdate(String tokenHash);
    boolean consume(String tokenId, Instant revokedAt);
    boolean markReplacement(String tokenId, String replacementId);
    int revokeFamily(String familyId, Instant revokedAt);
}
