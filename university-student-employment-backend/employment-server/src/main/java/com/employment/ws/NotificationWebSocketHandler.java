/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ws;

import com.employment.entity.SysUser;
import com.employment.mapper.SysUserMapper;
import com.employment.security.LoginUser;
import com.employment.security.TokenBlacklist;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 站内通知 WebSocket 处理器（单向推送）：
 * 连接 ws://localhost:8080/ws/notification?token=<JWT>
 * 服务端推送消息体：{ "type": "NOTIFICATION", "content": "...", "unreadCount": n }
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationWebSocketHandler extends TextWebSocketHandler {

    private final ObjectMapper objectMapper;
    private final TokenBlacklist tokenBlacklist;
    private final SysUserMapper users;

    /** userId -> 会话集合（一个用户可多端在线） */
    private static final Map<Long, Set<WebSocketSession>> USER_SESSIONS = new ConcurrentHashMap<>();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Long userId = (Long) session.getAttributes().get(JwtHandshakeInterceptor.ATTR_USER_ID);
        if (userId != null) {
            USER_SESSIONS.computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet()).add(session);
            log.debug("WebSocket 连接建立: userId={}, session={}", userId, session.getId());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Long userId = (Long) session.getAttributes().get(JwtHandshakeInterceptor.ATTR_USER_ID);
        if (userId != null) {
            Set<WebSocketSession> sessions = USER_SESSIONS.get(userId);
            if (sessions != null) {
                sessions.remove(session);
                if (sessions.isEmpty()) {
                    USER_SESSIONS.remove(userId);
                }
            }
        }
    }

    /**
     * 向指定用户的所有会话推送通知（未读红点消息）
     */
    public void pushToUser(Long userId, String content, long unreadCount) {
        Set<WebSocketSession> sessions = USER_SESSIONS.get(userId);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        SysUser user = users.selectById(userId);
        try {
            Map<String, Object> payload = Map.of(
                    "type", "NOTIFICATION",
                    "content", content == null ? "" : content,
                    "unreadCount", unreadCount);
            TextMessage message = new TextMessage(objectMapper.writeValueAsString(payload));
            for (WebSocketSession session : sessions) {
                if (!session.isOpen()) continue;
                var attributes = session.getAttributes();
                String tokenKey = (String) attributes.get(JwtHandshakeInterceptor.ATTR_TOKEN_KEY);
                String sessionId = (String) attributes.get(JwtHandshakeInterceptor.ATTR_SESSION_ID);
                long expiry = (long) attributes.get(JwtHandshakeInterceptor.ATTR_EXPIRY);
                if (user == null || !LoginUser.statusEnabled(user.getStatus())
                        || !Integer.valueOf(user.getCredentialVersion()).equals(
                                attributes.get(JwtHandshakeInterceptor.ATTR_CREDENTIAL_VERSION))
                        || expiry <= System.currentTimeMillis() || tokenBlacklist.isRevoked(tokenKey, sessionId)) {
                    session.close(CloseStatus.POLICY_VIOLATION);
                    continue;
                }
                session.sendMessage(message);
            }
        } catch (IOException e) {
            log.warn("WebSocket 推送失败: {}", e.getMessage());
        }
    }
}
