/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.sms;

import com.employment.common.constant.ResultCode;
import com.employment.common.exception.BusinessException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;

@Slf4j
@Component
public class SmsDelivery {

    private static final String HOST = "sms.tencentcloudapi.com";
    private static final String CONTENT_TYPE = "application/json; charset=utf-8";
    private static final String ALGORITHM = "TC3-HMAC-SHA256";
    private static final String SIGNED_HEADERS = "content-type;host;x-tc-action";

    private final SmsProperties properties;
    private final ObjectMapper mapper;
    private final String provider;
    private final DemoSmsInbox inbox;
    private final byte[] localPreviewKey;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    public SmsDelivery(SmsProperties properties, ObjectMapper mapper, Environment environment,
                       ObjectProvider<DemoSmsInbox> inboxProvider,
                       @Value("${employment.sms.local-preview-key:}") String localPreviewKey) {
        this.properties = properties;
        this.mapper = mapper;
        provider = properties.provider() == null ? "disabled" : properties.provider();
        inbox = inboxProvider.getIfAvailable();
        this.localPreviewKey = environment.matchesProfiles("dev & !prod & !demo")
                ? localPreviewKey.getBytes(UTF_8) : new byte[0];
        switch (provider) {
            case "disabled" -> { }
            case "mock" -> {
                if (!environment.matchesProfiles("dev & !prod")) {
                    throw new IllegalStateException("SMS mock is restricted to the dev profile");
                }
            }
            case "tencent" -> {
                if (properties.tencent() == null || !properties.tencent().configured()) {
                    throw new IllegalStateException("Tencent SMS configuration is incomplete");
                }
            }
            case "inbox" -> {
                if (!environment.matchesProfiles("demo & !prod") || inbox == null) {
                    throw new IllegalStateException("The SMS inbox is restricted to the demo profile");
                }
            }
            default -> throw new IllegalStateException("Unknown employment.sms.provider");
        }
    }

    public boolean available() {
        return !provider.equals("disabled");
    }

    public String channel() {
        return provider;
    }

    public boolean canPreview(String key) {
        return provider.equals("mock") && key != null && localPreviewKey.length >= 32
                && MessageDigest.isEqual(localPreviewKey, key.getBytes(UTF_8));
    }

    public void requireRecipient(String phone) {
        if (inbox != null) inbox.requirePaired(phone);
    }

    public void send(String phone, String code, Instant expiresAt) {
        if (inbox != null) {
            inbox.deliver(phone, code, expiresAt);
            return;
        }
        if (provider.equals("mock")) {
            log.info("本地短信模拟 [+86*******{}] 验证码 {}", phone.substring(7), code);
            return;
        }
        if (!provider.equals("tencent")) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "短信服务暂未开启");
        }

        SmsProperties.Tencent config = properties.tencent();
        try {
            String payload = mapper.writeValueAsString(Map.of(
                    "PhoneNumberSet", List.of("+86" + phone),
                    "SmsSdkAppId", config.appId(),
                    "SignName", config.signName(),
                    "TemplateId", config.templateId(),
                    "TemplateParamSet", List.of(code)));
            Instant now = Instant.now();
            HttpRequest request = HttpRequest.newBuilder(URI.create("https://" + HOST + "/"))
                    .timeout(Duration.ofSeconds(6))
                    .header("Content-Type", CONTENT_TYPE)
                    .header("X-TC-Action", "SendSms")
                    .header("X-TC-Version", "2021-01-11")
                    .header("X-TC-Region", config.region())
                    .header("X-TC-Timestamp", Long.toString(now.getEpochSecond()))
                    .header("Authorization", authorization(config, payload, now))
                    .POST(HttpRequest.BodyPublishers.ofString(payload, UTF_8))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(UTF_8));
            if (response.statusCode() != 200) {
                log.warn("Tencent SMS returned HTTP {}", response.statusCode());
                throw deliveryFailed();
            }
            JsonNode result = mapper.readTree(response.body()).path("Response");
            if (!"Ok".equals(result.path("SendStatusSet").path(0).path("Code").asText())) {
                log.warn("Tencent SMS rejected the request, requestId={}", result.path("RequestId").asText());
                throw deliveryFailed();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw deliveryFailed();
        } catch (IOException | GeneralSecurityException e) {
            log.warn("Tencent SMS delivery failed ({})", e.getClass().getSimpleName());
            throw deliveryFailed();
        }
    }

    private static BusinessException deliveryFailed() {
        return new BusinessException(ResultCode.INTERNAL_ERROR, "验证码发送失败，请稍后重试");
    }

    static String authorization(SmsProperties.Tencent config, String payload, Instant now)
            throws GeneralSecurityException {
        String date = now.atOffset(ZoneOffset.UTC).toLocalDate().toString();
        String scope = date + "/sms/tc3_request";
        String canonical = "POST\n/\n\ncontent-type:" + CONTENT_TYPE + "\nhost:" + HOST
                + "\nx-tc-action:sendsms\n\n" + SIGNED_HEADERS + "\n" + sha256(payload);
        String toSign = ALGORITHM + "\n" + now.getEpochSecond() + "\n" + scope + "\n" + sha256(canonical);
        byte[] dateKey = hmac(("TC3" + config.secretKey()).getBytes(UTF_8), date);
        byte[] serviceKey = hmac(dateKey, "sms");
        byte[] signingKey = hmac(serviceKey, "tc3_request");
        String signature = HexFormat.of().formatHex(hmac(signingKey, toSign));
        return ALGORITHM + " Credential=" + config.secretId() + "/" + scope +
                ", SignedHeaders=" + SIGNED_HEADERS + ", Signature=" + signature;
    }

    private static String sha256(String value) throws GeneralSecurityException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)));
    }

    private static byte[] hmac(byte[] key, String value) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(value.getBytes(UTF_8));
    }
}
