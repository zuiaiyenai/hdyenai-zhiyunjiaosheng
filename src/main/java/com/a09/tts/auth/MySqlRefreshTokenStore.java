package com.a09.tts.auth;

import com.a09.tts.mapper.RefreshTokenMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

@Component
@Profile("!nodb")
public class MySqlRefreshTokenStore implements RefreshTokenStore {
    private final RefreshTokenMapper mapper;

    public MySqlRefreshTokenStore(RefreshTokenMapper mapper) {
        this.mapper = mapper;
    }

    public void save(RefreshTokenRecord token) { mapper.insert(token); }
    public Optional<RefreshTokenRecord> findByHash(String tokenHash) {
        return Optional.ofNullable(mapper.findByHash(tokenHash));
    }
    public Optional<RefreshTokenRecord> findByHashForUpdate(String tokenHash) {
        return Optional.ofNullable(mapper.findByHashForUpdate(tokenHash));
    }
    public boolean consume(String tokenId, Instant revokedAt) {
        return mapper.consume(tokenId, revokedAt) == 1;
    }
    public boolean markReplacement(String tokenId, String replacementId) {
        return mapper.markReplacement(tokenId, replacementId) == 1;
    }
    public int revokeFamily(String familyId, Instant revokedAt) {
        return mapper.revokeFamily(familyId, revokedAt);
    }
}
