/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import com.employment.entity.NotificationOutbox.Status;

import java.time.LocalDateTime;

/** 运营信息，时间字段均为 UTC。 */
public record NotificationDeliveryVO(
        Long id, Long userId, Status status, int failedAttempts, int manualRetries,
        LocalDateTime createdAt, LocalDateTime nextAttemptAt, LocalDateTime deliveredAt,
        Long notificationId, String lastError, Long lastRetriedBy, LocalDateTime lastRetriedAt) {
}
