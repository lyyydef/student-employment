/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("notification_outbox")
public class NotificationOutbox {

    public enum Status { PENDING, DELIVERED, DEAD_LETTER }

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String content;
    private Notification.Kind kind;
    private Status status;
    private Integer failedAttempts;
    private Long revision;
    private LocalDateTime nextAttemptAt;
    private LocalDateTime createdAt;
    private LocalDateTime deliveredAt;
    private Long notificationId;
    private String lastError;
    private Integer manualRetries;
    private Long lastRetriedBy;
    private LocalDateTime lastRetriedAt;
}
