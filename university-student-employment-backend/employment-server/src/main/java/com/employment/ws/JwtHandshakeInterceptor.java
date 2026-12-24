/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ws;

import com.employment.common.enums.UserStatus;
import com.employment.entity.SysUser;
import com.employment.mapper.SysUserMapper;
import com.employment.security.JwtUtil;
import com.employment.security.TokenBlacklist;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;

/**
 * WebSocket 握手拦截器：校验 query 参数 token（JWT），
 * 通过后把 userId 写入 session attributes
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtHandshakeInterceptor implements HandshakeInterceptor {

    public static final String ATTR_USER_ID = "userId";
    static final String ATTR_TOKEN_KEY = "tokenKey";
    static final String ATTR_SESSION_ID = "sessionId";
    static final String ATTR_EXPIRY = "expiresAt";
    static final String ATTR_CREDENTIAL_VERSION = "credentialVersion";

    private final JwtUtil jwtUtil;
    private final SysUserMapper sysUserMapper;
    private final TokenBlacklist tokenBlacklist;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        String query = request.getURI().getQuery();
        String token = null;
        if (StringUtils.hasText(query)) {
            for (String pair : query.split("&")) {
                if (pair.startsWith("token=")) {
                    token = pair.substring("token=".length());
                }
            }
        }
        Claims claims = token == null ? null : jwtUtil.parse(token);
        if (claims == null || claims.getExpiration() == null
                || !JwtUtil.TYPE_ACCESS.equals(claims.get(JwtUtil.CLAIM_TYPE, String.class))) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        String tokenKey = TokenBlacklist.tokenKey(token, claims);
        String sessionId = claims.get(JwtUtil.CLAIM_SESSION_ID, String.class);
        if (tokenBlacklist.isRevoked(tokenKey, sessionId)) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        Long userId = ((Number) claims.get(JwtUtil.CLAIM_USER_ID)).longValue();
        SysUser user = sysUserMapper.selectById(userId);
        if (user == null || user.getStatus() != UserStatus.ENABLED.getCode()
                || user.getCredentialVersion() != JwtUtil.credentialVersion(claims)) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        attributes.put(ATTR_USER_ID, userId);
        attributes.put(ATTR_TOKEN_KEY, tokenKey);
        if (sessionId != null) attributes.put(ATTR_SESSION_ID, sessionId);
        attributes.put(ATTR_EXPIRY, claims.getExpiration().getTime());
        attributes.put(ATTR_CREDENTIAL_VERSION, user.getCredentialVersion());
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
    }
}
