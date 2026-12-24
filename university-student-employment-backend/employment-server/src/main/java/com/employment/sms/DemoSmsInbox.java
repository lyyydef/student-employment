/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.sms;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.employment.common.constant.ResultCode;
import com.employment.common.exception.BusinessException;
import com.employment.dto.RegisterRequest;
import com.employment.entity.AccountPhone;
import com.employment.mapper.AccountPhoneMapper;
import com.employment.service.AuthService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

import static java.nio.charset.StandardCharsets.UTF_8;

@Service
@Profile("demo & !prod")
@ConditionalOnProperty(name = "employment.sms.provider", havingValue = "inbox")
public class DemoSmsInbox {

    private static final Duration SESSION_LIFE = Duration.ofMinutes(20);
    private static final int MAX_MESSAGES = 5;

    private final Cache<String, Session> sessions = Caffeine.newBuilder()
            .expireAfterWrite(SESSION_LIFE).maximumSize(64).build();
    private final SecureRandom random = new SecureRandom();
    private final AccountPhoneMapper phones;
    private final AuthService auth;
    private final byte[] operatorKey;
    private final String publicOrigin;

    public DemoSmsInbox(AccountPhoneMapper phones, AuthService auth,
                        @Value("${employment.sms.demo-key}") String operatorKey,
                        @Value("${employment.sms.demo-origin:}") String publicOrigin) {
        if (operatorKey.length() < 24) {
            throw new IllegalArgumentException("The demo SMS key must contain at least 24 characters");
        }
        this.phones = phones;
        this.auth = auth;
        this.operatorKey = operatorKey.getBytes(UTF_8);
        this.publicOrigin = publicOrigin;
    }

    public synchronized Invitation create(String key) {
        if (!MessageDigest.isEqual(operatorKey, key.getBytes(UTF_8))) {
            throw new BusinessException(ResultCode.FORBIDDEN, "演示访问密钥不正确");
        }
        String phone = allocatePhone();
        RegisterRequest account = registerDemoStudent();
        String pairKey = randomKey();
        Instant expiresAt = Instant.now().plus(SESSION_LIFE);
        sessions.put(pairKey, new Session(phone, expiresAt));
        return new Invitation(phone, pairKey, expiresAt, publicOrigin, account.getUsername(), account.getPassword());
    }

    public synchronized PairState state(String pairKey) {
        Session session = sessions.getIfPresent(pairKey);
        if (session == null) throw sessionExpired();
        return new PairState(session.readerKey != null);
    }

    public synchronized Receiver pair(String pairKey) {
        Session session = sessions.getIfPresent(pairKey);
        if (session == null) throw sessionExpired();
        if (session.readerKey != null) {
            throw new BusinessException(ResultCode.CONFLICT, "此二维码已配对，请在电脑端创建新收件箱");
        }
        session.readerKey = randomKey();
        return new Receiver(session.readerKey);
    }

    public synchronized Mailbox read(String readerKey) {
        Session session = sessions.asMap().values().stream()
                .filter(candidate -> readerKey.equals(candidate.readerKey))
                .findFirst().orElseThrow(DemoSmsInbox::sessionExpired);
        Instant now = Instant.now();
        session.messages.removeIf(message -> !now.isBefore(message.expiresAt()));
        return new Mailbox(session.phone, session.expiresAt, List.copyOf(session.messages));
    }

    public synchronized void requirePaired(String phone) {
        recipient(phone);
    }

    public synchronized void deliver(String phone, String code, Instant expiresAt) {
        Session session = recipient(phone);
        if (session.messages.size() >= MAX_MESSAGES) session.messages.removeLast();
        session.messages.addFirst(new Message(code, Instant.now(), expiresAt));
    }

    private Session recipient(String phone) {
        return sessions.asMap().values().stream()
                .filter(session -> session.phone.equals(phone) && session.readerKey != null)
                .findFirst().orElseThrow(() -> new BusinessException(ResultCode.BAD_REQUEST,
                        "请先扫码配对演示收件箱，并使用页面分配的测试手机号"));
    }

    private String allocatePhone() {
        for (int attempt = 0; attempt < 12; attempt++) {
            String phone = "19900" + String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
            boolean inUse = sessions.asMap().values().stream().anyMatch(session -> session.phone.equals(phone));
            if (!inUse && !phones.exists(Wrappers.<AccountPhone>lambdaQuery().eq(AccountPhone::getPhone, phone))) {
                return phone;
            }
        }
        throw new BusinessException(ResultCode.INTERNAL_ERROR, "暂时无法分配演示手机号，请重试");
    }

    private RegisterRequest registerDemoStudent() {
        RegisterRequest account = new RegisterRequest();
        account.setUsername("demo_" + randomKey().replace('-', '_').substring(0, 14));
        account.setPassword(randomKey().substring(0, 14));
        account.setRoleKey("STUDENT");
        account.setRealName("演示学生");
        account.setMajor("软件工程");
        account.setEducation("本科");
        account.setGraduationYear(LocalDate.now().getYear() + 1);
        auth.register(account);
        return account;
    }

    private String randomKey() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static BusinessException sessionExpired() {
        return new BusinessException(ResultCode.NOT_FOUND, "演示收件箱已过期，请重新配对");
    }

    private static final class Session {
        final String phone;
        final Instant expiresAt;
        final Deque<Message> messages = new ArrayDeque<>();
        String readerKey;

        Session(String phone, Instant expiresAt) {
            this.phone = phone;
            this.expiresAt = expiresAt;
        }
    }

    public record Invitation(String phone, String pairKey, Instant expiresAt,
                             String publicOrigin, String username, String password) { }
    public record PairState(boolean paired) { }
    public record Receiver(String readerKey) { }
    public record Mailbox(String phone, Instant expiresAt, List<Message> messages) { }
    public record Message(String code, Instant sentAt, Instant expiresAt) { }
}
