/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface JwtRevocationMapper {
    @Insert("INSERT IGNORE INTO jwt_revocation (revocation_key, expires_at) VALUES (#{key}, #{expiresAt})")
    int insertIfAbsent(@Param("key") String key, @Param("expiresAt") long expiresAt);

    @Select("""
            SELECT EXISTS (
                SELECT 1 FROM jwt_revocation
                WHERE revocation_key IN (#{tokenKey}, #{sessionKey,jdbcType=VARCHAR})
                  AND expires_at > #{now}
            )
            """)
    boolean isRevoked(@Param("tokenKey") String tokenKey, @Param("sessionKey") String sessionKey, @Param("now") long now);

    @Delete("DELETE FROM jwt_revocation WHERE expires_at <= #{now}")
    int deleteExpired(@Param("now") long now);
}
