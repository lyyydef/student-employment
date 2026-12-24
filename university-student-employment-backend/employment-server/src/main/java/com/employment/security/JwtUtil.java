/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;

/**
 * JWT 工具类：Access Token 2 小时 / Refresh Token 7 天（方案 V7 第六章）
 */
@Slf4j
@Component
public class JwtUtil {

    public static final String CLAIM_USER_ID = "uid";
    public static final String CLAIM_ROLE = "role";
    public static final String CLAIM_TYPE = "type";
    public static final String CLAIM_SESSION_ID = "sid";
    private static final String CLAIM_CREDENTIAL_VERSION = "cv";
    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    @Value("${employment.jwt.secret}")
    private String secret;

    @Value("${employment.jwt.access-token-expire-minutes:120}")
    private long accessExpireMinutes;

    @Value("${employment.jwt.refresh-token-expire-days:7}")
    private long refreshExpireDays;

    private SecretKey key;

    @PostConstruct
    public void init() {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String generateAccessToken(Long userId, String username, String roleKey, String sessionId) {
        return generateAccessToken(userId, username, roleKey, sessionId, 0);
    }

    public String generateAccessToken(Long userId, String username, String roleKey, String sessionId, int version) {
        return generate(userId, username, roleKey, TYPE_ACCESS, sessionId, version, getAccessExpireMillis());
    }

    public String generateAccessToken(Long userId, String username, String roleKey) {
        return generateAccessToken(userId, username, roleKey, null);
    }

    public String generateRefreshToken(Long userId, String username, String roleKey, String sessionId) {
        return generateRefreshToken(userId, username, roleKey, sessionId, 0);
    }

    public String generateRefreshToken(Long userId, String username, String roleKey, String sessionId, int version) {
        return generate(userId, username, roleKey, TYPE_REFRESH, sessionId, version, getRefreshExpireMillis());
    }

    public static int credentialVersion(Claims claims) {
        Integer version = claims.get(CLAIM_CREDENTIAL_VERSION, Integer.class);
        return version == null ? 0 : version;
    }

    private String generate(Long userId, String username, String roleKey, String type, String sessionId,
                            int version, long ttlMillis) {
        Date now = new Date();
        return Jwts.builder()
                // 同秒刷新也必须生成不同凭证，避免旧 Token 黑名单误伤新 Token。
                .id(UUID.randomUUID().toString())
                .subject(username)
                .claim(CLAIM_USER_ID, userId)
                .claim(CLAIM_ROLE, roleKey)
                .claim(CLAIM_TYPE, type)
                .claim(CLAIM_SESSION_ID, sessionId)
                .claim(CLAIM_CREDENTIAL_VERSION, version)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + ttlMillis))
                .signWith(key)
                .compact();
    }

    /**
     * 解析 Token，非法/过期返回 null
     */
    public Claims parse(String token) {
        try {
            return Jwts.parser().verifyWith(key).build()
                    .parseSignedClaims(token).getPayload();
        } catch (JwtException | IllegalArgumentException e) {
            log.warn("JWT 解析失败: {}", e.getMessage());
            return null;
        }
    }

    public Long getAccessExpireMillis() {
        return accessExpireMinutes * 60 * 1000;
    }

    public long getRefreshExpireMillis() {
        return refreshExpireDays * 24 * 60 * 60 * 1000;
    }
}
