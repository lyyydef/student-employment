/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.security;

import com.employment.mapper.JwtRevocationMapper;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import static java.nio.charset.StandardCharsets.UTF_8;

@Component
@RequiredArgsConstructor
public class TokenBlacklist {

    private final JwtRevocationMapper revocations;

    /** 数据库唯一键保证同一个刷新凭证只会被其中一个请求消费。 */
    public boolean revokeToken(String tokenKey, long expiry) {
        return revocations.insertIfAbsent(tokenKey, expiry) == 1;
    }

    public void revokeSession(String sessionId, long expiry) {
        revocations.insertIfAbsent(sessionKey(sessionId), expiry);
    }

    public boolean isRevoked(String tokenKey, String sessionId) {
        return revocations.isRevoked(tokenKey, sessionId == null ? null : sessionKey(sessionId),
                System.currentTimeMillis());
    }

    /** 仅接收已验签凭证。旧版无 jti 的令牌按签名输入识别。 */
    public static String tokenKey(String token, Claims claims) {
        String id = claims.getId();
        return id == null
                ? hash("token-payload:" + token.substring(0, token.lastIndexOf('.')))
                : hash("token-id:" + id);
    }

    private static String sessionKey(String sessionId) {
        return hash("session:" + sessionId);
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Scheduled(fixedRate = 60000)
    public void cleanExpired() {
        revocations.deleteExpired(System.currentTimeMillis());
    }
}
