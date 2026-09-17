package com.a09.tts.auth;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Component
@Profile("nodb")
public class InMemoryRefreshTokenStore implements RefreshTokenStore {
    private final ConcurrentHashMap<String, RefreshTokenRecord> byHash = new ConcurrentHashMap<>();

    public void save(RefreshTokenRecord token) { byHash.put(token.getTokenHash(), token); }
    public Optional<RefreshTokenRecord> findByHash(String tokenHash) {
        return Optional.ofNullable(byHash.get(tokenHash));
    }
    public synchronized Optional<RefreshTokenRecord> findByHashForUpdate(String tokenHash) {
        return findByHash(tokenHash);
    }
    public synchronized boolean consume(String tokenId, Instant revokedAt) {
        RefreshTokenRecord token = byHash.values().stream()
                .filter(value -> value.getTokenId().equals(tokenId))
                .findFirst().orElse(null);
        if (token == null || token.getRevokedAt() != null) {
            return false;
        }
        token.setRevokedAt(revokedAt);
        return true;
    }
    public synchronized boolean markReplacement(String tokenId, String replacementId) {
        RefreshTokenRecord token = byHash.values().stream()
                .filter(value -> value.getTokenId().equals(tokenId))
                .findFirst().orElse(null);
        if (token == null || token.getReplacedByTokenId() != null) {
            return false;
        }
        token.setReplacedByTokenId(replacementId);
        return true;
    }
    public synchronized int revokeFamily(String familyId, Instant revokedAt) {
        int revoked = 0;
        for (RefreshTokenRecord token : byHash.values()) {
            if (familyId.equals(token.getFamilyId()) && token.getRevokedAt() == null) {
                token.setRevokedAt(revokedAt);
                revoked++;
            }
        }
        return revoked;
    }
}
