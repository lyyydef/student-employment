/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.sms;

import com.employment.common.exception.BusinessException;
import com.employment.mapper.AccountPhoneMapper;
import com.employment.service.AuthService;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class DemoSmsInboxTest {
    private static final String KEY = "demonstration-test-key-24-characters";
    private final DemoSmsInbox inbox = new DemoSmsInbox(mock(AccountPhoneMapper.class),
            mock(AuthService.class), KEY, "https://demo.example.test");

    @Test
    void requiresOperatorAccessAndAnActiveReceiver() {
        assertThatThrownBy(() -> inbox.create("wrong")).isInstanceOf(BusinessException.class);
        var invite = inbox.create(KEY);
        assertThat(invite.phone()).matches("19900[0-9]{6}");
        assertThat(invite.username()).matches("demo_[A-Za-z0-9_]{14}");
        assertThat(invite.publicOrigin()).isEqualTo("https://demo.example.test");
        assertThat(inbox.state(invite.pairKey()).paired()).isFalse();
        assertThatThrownBy(() -> inbox.requirePaired(invite.phone())).isInstanceOf(BusinessException.class);
        inbox.pair(invite.pairKey());
        assertThat(inbox.state(invite.pairKey()).paired()).isTrue();
        inbox.requirePaired(invite.phone());
    }

    @Test
    void readerCannotReadOtherInboxAndExpiredCodesDisappear() {
        var first = inbox.create(KEY);
        var second = inbox.create(KEY);
        var firstReader = inbox.pair(first.pairKey());
        var secondReader = inbox.pair(second.pairKey());
        inbox.deliver(first.phone(), "123456", Instant.now().plusSeconds(60));
        inbox.deliver(first.phone(), "987654", Instant.now().minusSeconds(1));

        assertThat(inbox.read(firstReader.readerKey()).messages())
                .extracting(DemoSmsInbox.Message::code).containsExactly("123456");
        assertThat(inbox.read(secondReader.readerKey()).messages()).isEmpty();
        assertThatThrownBy(() -> inbox.read(first.pairKey())).isInstanceOf(BusinessException.class);
    }

    @Test
    void onlyOneDeviceCanClaimAPairingCode() throws Exception {
        var invite = inbox.create(KEY);
        Callable<Boolean> attempt = () -> {
            try {
                inbox.pair(invite.pairKey());
                return true;
            } catch (BusinessException ignored) {
                return false;
            }
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var results = executor.invokeAll(List.of(attempt, attempt));
            assertThat(List.of(results.getFirst().get(), results.getLast().get())).containsExactlyInAnyOrder(true, false);
        }
    }
}
