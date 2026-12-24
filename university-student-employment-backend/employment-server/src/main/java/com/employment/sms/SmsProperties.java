/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.sms;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.util.stream.Stream;

@ConfigurationProperties("employment.sms")
public record SmsProperties(String provider, Tencent tencent) {

    public record Tencent(String secretId, String secretKey, String appId,
                          String signName, String templateId, String region) {

        boolean configured() {
            return Stream.of(secretId, secretKey, appId, signName, templateId, region)
                    .allMatch(StringUtils::hasText);
        }
    }
}
