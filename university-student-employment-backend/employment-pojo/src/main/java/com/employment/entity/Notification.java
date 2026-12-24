/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 站内通知表（P0 落库 + WebSocket 单向推送未读红点）
 */
@Data
@TableName("notification")
public class Notification {
    public enum Kind { ADMIN_MESSAGE, PASSWORD_RESET }

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String content;

    private Kind kind;

    /** 1 已读 / 0 未读 */
    private Integer isRead;

    private LocalDateTime createTime;
}
