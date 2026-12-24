/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class JwtUtilTest {
    private JwtUtil jwt;

    @BeforeEach void setUp() {
        jwt = new JwtUtil();
        ReflectionTestUtils.setField(jwt, "secret", "test-only-secret-key-at-least-thirty-two-bytes-long");
        ReflectionTestUtils.setField(jwt, "accessExpireMinutes", 120L);
        ReflectionTestUtils.setField(jwt, "refreshExpireDays", 7L);
        jwt.init();
    }

    @Test void successiveRefreshTokensHaveUniqueKeysWithinTheSameSession() {
        String oldToken = jwt.generateRefreshToken(1L, "student", "STUDENT", "session");
        String newToken = jwt.generateRefreshToken(1L, "student", "STUDENT", "session");
        var oldClaims = jwt.parse(oldToken);
        var newClaims = jwt.parse(newToken);
        assertThat(oldClaims.getId()).isNotBlank().isNotEqualTo(newClaims.getId());
        assertThat(oldClaims.get(JwtUtil.CLAIM_SESSION_ID)).isEqualTo(newClaims.get(JwtUtil.CLAIM_SESSION_ID));
        assertThat(TokenBlacklist.tokenKey(oldToken, oldClaims))
                .isNotEqualTo(TokenBlacklist.tokenKey(newToken, newClaims));
        assertThat(newClaims.get(JwtUtil.CLAIM_TYPE)).isEqualTo(JwtUtil.TYPE_REFRESH);
    }

    @Test void successiveAccessTokensHaveIndependentIds() {
        String first = jwt.generateAccessToken(1L, "student", "STUDENT");
        String second = jwt.generateAccessToken(1L, "student", "STUDENT");
        assertThat(jwt.parse(first).getId()).isNotBlank().isNotEqualTo(jwt.parse(second).getId());
        assertThat(jwt.parse(second).get(JwtUtil.CLAIM_TYPE)).isEqualTo(JwtUtil.TYPE_ACCESS);
    }
}
