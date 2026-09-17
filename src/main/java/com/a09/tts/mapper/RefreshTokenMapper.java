package com.a09.tts.mapper;

import com.a09.tts.auth.RefreshTokenRecord;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;

@Mapper
public interface RefreshTokenMapper {
    @Insert("INSERT INTO refresh_token(token_id, user_id, family_id, token_hash, expires_at, created_at) " +
            "VALUES (#{tokenId}, #{userId}, #{familyId}, #{tokenHash}, #{expiresAt}, #{createdAt})")
    int insert(RefreshTokenRecord token);

    @Select("SELECT token_id AS tokenId, user_id AS userId, family_id AS familyId, " +
            "token_hash AS tokenHash, expires_at AS expiresAt, created_at AS createdAt, " +
            "revoked_at AS revokedAt, replaced_by_token_id AS replacedByTokenId " +
            "FROM refresh_token WHERE token_hash = #{tokenHash}")
    RefreshTokenRecord findByHash(String tokenHash);

    @Select("SELECT token_id AS tokenId, user_id AS userId, family_id AS familyId, " +
            "token_hash AS tokenHash, expires_at AS expiresAt, created_at AS createdAt, " +
            "revoked_at AS revokedAt, replaced_by_token_id AS replacedByTokenId " +
            "FROM refresh_token WHERE token_hash = #{tokenHash} FOR UPDATE")
    RefreshTokenRecord findByHashForUpdate(String tokenHash);

    @Update("UPDATE refresh_token SET revoked_at = #{revokedAt} " +
            "WHERE token_id = #{tokenId} AND revoked_at IS NULL")
    int consume(@Param("tokenId") String tokenId, @Param("revokedAt") Instant revokedAt);

    @Update("UPDATE refresh_token SET replaced_by_token_id = #{replacementId} " +
            "WHERE token_id = #{tokenId} AND replaced_by_token_id IS NULL")
    int markReplacement(@Param("tokenId") String tokenId,
                        @Param("replacementId") String replacementId);

    @Update("UPDATE refresh_token SET revoked_at = #{revokedAt} " +
            "WHERE family_id = #{familyId} AND revoked_at IS NULL")
    int revokeFamily(@Param("familyId") String familyId,
                     @Param("revokedAt") Instant revokedAt);
}
