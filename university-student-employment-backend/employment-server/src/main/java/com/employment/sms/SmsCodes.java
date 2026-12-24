/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.sms;

import com.employment.common.constant.ResultCode;
import com.employment.common.exception.BusinessException;
import com.employment.config.FixedWindowRateLimiter;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.nio.charset.StandardCharsets.UTF_8;

@Component
public class SmsCodes {

    private static final Duration LIFE = Duration.ofMinutes(5);
    private static final Duration RESEND_DELAY = Duration.ofSeconds(60);
    private static final Duration QUOTA_WINDOW = Duration.ofDays(1);
    private static final int MAX_ATTEMPTS = 5;
    private static final int MAX_PER_PHONE = 5;
    private static final int MAX_SENDS_PER_MINUTE = 30;

    private final Cache<Key, Challenge> challenges = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(LIFE).build();
    private final Cache<QuotaKey, Quota> quotas = Caffeine.newBuilder()
            .maximumSize(100_000).expireAfterWrite(QUOTA_WINDOW).build();
    private final SecureRandom random = new SecureRandom();
    private final SmsDelivery delivery;
    private final FixedWindowRateLimiter limiter;
    private final Clock clock;

    @Autowired
    public SmsCodes(SmsDelivery delivery, FixedWindowRateLimiter limiter) {
        this(delivery, limiter, Clock.systemUTC());
    }

    SmsCodes(SmsDelivery delivery, FixedWindowRateLimiter limiter, Clock clock) {
        this.delivery = delivery;
        this.limiter = limiter;
        this.clock = clock;
    }

    public boolean available() {
        return delivery.available();
    }

    public String channel() {
        return delivery.channel();
    }

    public String send(Key key, boolean deliver, String localPreviewKey) {
        if (!available()) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "短信服务暂未开启");
        }
        if (deliver) delivery.requireRecipient(key.phone());
        Instant now = clock.instant();
        boolean binding = key.bindingUserId() != null;
        // 仅返回中立响应的未绑定登录请求不占用真实发码的冷却或额度。
        quotas.asMap().compute(new QuotaKey(key.phone(), deliver), (scope, quota) -> {
            if (quota == null || !now.isBefore(quota.windowEnd())) {
                quota = new Quota(now.plus(QUOTA_WINDOW), Instant.MIN, Instant.MIN, 0);
            }
            if (quota.sent() >= MAX_PER_PHONE) {
                throw new BusinessException(ResultCode.TOO_MANY_REQUESTS, "该手机号在 24 小时内的验证码请求次数已达上限");
            }
            Instant nextSend = binding ? quota.nextBinding() : quota.nextLogin();
            if (now.isBefore(nextSend)) {
                long seconds = Math.max(1, (Duration.between(now, nextSend).toMillis() + 999) / 1000);
                throw new BusinessException(ResultCode.TOO_MANY_REQUESTS, "请在 " + seconds + " 秒后重新获取验证码");
            }
            Instant next = now.plus(RESEND_DELAY);
            return new Quota(quota.windowEnd(), binding ? next : quota.nextBinding(),
                    binding ? quota.nextLogin() : next, quota.sent() + 1);
        });

        if (!deliver) return null;
        if (!limiter.tryAcquire("sms:delivery", MAX_SENDS_PER_MINUTE)) {
            throw new BusinessException(ResultCode.TOO_MANY_REQUESTS, "短信请求较多，请稍后再试");
        }
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        Challenge challenge = new Challenge(code.getBytes(UTF_8), now.plus(LIFE), MAX_ATTEMPTS);
        challenges.put(key, challenge);
        try {
            delivery.send(key.phone(), code, challenge.expires());
        } catch (RuntimeException e) {
            challenges.asMap().remove(key, challenge);
            throw e;
        }
        return delivery.canPreview(localPreviewKey) ? code : null;
    }

    public boolean consume(Key key, String code) {
        AtomicBoolean accepted = new AtomicBoolean(false);
        challenges.asMap().computeIfPresent(key, (ignored, challenge) -> {
            if (!clock.instant().isBefore(challenge.expires())) return null;
            if (MessageDigest.isEqual(challenge.code(), code.getBytes(UTF_8))) {
                accepted.set(true);
                return null;
            }
            return challenge.attempts() <= 1 ? null
                    : new Challenge(challenge.code(), challenge.expires(), challenge.attempts() - 1);
        });
        return accepted.get();
    }

    public record Key(String phone, Long bindingUserId) {
        public static Key login(String phone) {
            return new Key(phone, null);
        }

        public static Key bind(String phone, long userId) {
            return new Key(phone, userId);
        }
    }

    private record Challenge(byte[] code, Instant expires, int attempts) { }

    private record QuotaKey(String phone, boolean deliver) { }

    private record Quota(Instant windowEnd, Instant nextBinding, Instant nextLogin, int sent) { }
}
