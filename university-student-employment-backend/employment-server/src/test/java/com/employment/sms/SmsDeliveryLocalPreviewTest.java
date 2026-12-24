/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.sms;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class SmsDeliveryLocalPreviewTest {
    private static final String KEY = "a".repeat(64);

    @Test
    void requiresBothMockModeAndTheLocalProxyKey() {
        assertThat(sender("mock", "dev").canPreview(KEY)).isTrue();
        assertThat(sender("mock", "dev").canPreview(null)).isFalse();
        assertThat(sender("mock", "dev").canPreview("incorrect")).isFalse();
        assertThat(sender("mock", "dev", "demo").canPreview(KEY)).isFalse();
        assertThat(sender("disabled", "prod").canPreview(KEY)).isFalse();
    }

    @SuppressWarnings("unchecked")
    private SmsDelivery sender(String mode, String... profiles) {
        var environment = new MockEnvironment();
        environment.setActiveProfiles(profiles);
        ObjectProvider<DemoSmsInbox> inbox = mock(ObjectProvider.class);
        return new SmsDelivery(new SmsProperties(mode, null), new ObjectMapper(), environment, inbox, KEY);
    }
}
