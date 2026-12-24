/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.sms;

import com.employment.common.exception.BusinessException;
import com.employment.config.FixedWindowRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SmsCodesTest {

    private static final String PHONE = "13800000001";
    private final SmsDelivery delivery = mock(SmsDelivery.class);
    private final Clock clock = mock(Clock.class);
    private final SmsCodes codes = new SmsCodes(delivery, new FixedWindowRateLimiter(), clock);
    private Instant now = Instant.parse("2026-11-27T00:00:00Z");

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenAnswer(ignored -> now);
        when(delivery.available()).thenReturn(true);
    }

    @Test
    void codeIsScopedAndOnlyOneConcurrentAttemptConsumesIt() throws Exception {
        var binding = SmsCodes.Key.bind(PHONE, 7);
        String code = sendAndCapture(binding);
        assertThat(codes.consume(SmsCodes.Key.login(PHONE), code)).isFalse();
        assertThat(codes.consume(SmsCodes.Key.bind(PHONE, 8), code)).isFalse();

        try (var executor = Executors.newFixedThreadPool(8)) {
            var attempts = IntStream.range(0, 16)
                    .mapToObj(i -> (Callable<Boolean>) () -> codes.consume(binding, code)).toList();
            int accepted = 0;
            for (var result : executor.invokeAll(attempts)) {
                if (result.get()) accepted++;
            }
            assertThat(accepted).isEqualTo(1);
        }
        assertThat(codes.consume(binding, code)).isFalse();
    }

    @Test
    void invalidAttemptsExhaustTheCodeAndSendingHasAPerNumberCooldown() {
        var login = SmsCodes.Key.login(PHONE);
        String code = sendAndCapture(login);
        assertThatThrownBy(() -> codes.send(login, true, null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("60 秒");
        String wrong = code.equals("000000") ? "000001" : "000000";
        for (int i = 0; i < 5; i++) {
            assertThat(codes.consume(login, wrong)).isFalse();
        }
        assertThat(codes.consume(login, code)).isFalse();
    }

    @Test
    void bindingAndLoginHaveIndependentCooldownsAndShareTheSendQuota() {
        var binding = SmsCodes.Key.bind(PHONE, 7);
        var login = SmsCodes.Key.login(PHONE);

        codes.send(binding, true, null);
        codes.send(login, true, null);
        assertThatThrownBy(() -> codes.send(SmsCodes.Key.bind(PHONE, 8), true, null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("60 秒");
        assertThatThrownBy(() -> codes.send(login, true, null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("60 秒");

        now = now.plusSeconds(60);
        codes.send(binding, true, null);
        codes.send(login, true, null);
        now = now.plusSeconds(60);
        codes.send(login, true, null);
        assertThatThrownBy(() -> codes.send(binding, true, null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("24 小时");
    }

    @Test
    void unboundLoginDoesNotDelayActualBindingOrLoginSends() {
        var login = SmsCodes.Key.login(PHONE);
        codes.send(login, false, null);
        codes.send(SmsCodes.Key.bind(PHONE, 7), true, null);
        codes.send(login, true, null);
    }

    @Test
    void codeExpiresDespiteIncorrectAttempts() {
        var login = SmsCodes.Key.login(PHONE);
        String code = sendAndCapture(login);
        now = now.plus(Duration.ofMinutes(4));
        assertThat(codes.consume(login, "invalid")).isFalse();
        now = now.plus(Duration.ofMinutes(1));
        assertThat(codes.consume(login, code)).isFalse();
    }

    @Test
    void previewReturnsTheSameCodeSentAndNeverReturnsACodeForAnUnboundLogin() {
        var login = SmsCodes.Key.login(PHONE);
        when(delivery.canPreview("local-key")).thenReturn(true);

        String preview = codes.send(login, true, "local-key");
        assertThat(preview).matches("[0-9]{6}");
        verify(delivery).send(eq(PHONE), eq(preview), any(Instant.class));
        assertThat(codes.consume(login, preview)).isTrue();
        assertThat(codes.send(SmsCodes.Key.login("13800000002"), false, "local-key")).isNull();
    }

    private String sendAndCapture(SmsCodes.Key key) {
        assertThat(codes.send(key, true, null)).isNull();
        var captured = ArgumentCaptor.forClass(String.class);
        verify(delivery).send(eq(PHONE), captured.capture(), any(Instant.class));
        assertThat(captured.getValue()).matches("[0-9]{6}");
        return captured.getValue();
    }
}
