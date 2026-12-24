/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import com.employment.entity.Notification;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 站内通知 VO
 */
@Data
@Builder
@Schema(description = "站内通知")
public class NotificationVO {

    @Schema(description = "通知ID")
    private Long id;

    @Schema(description = "通知内容")
    private String content;

    private Notification.Kind kind;

    @Schema(description = "是否已读：1已读/0未读")
    private Integer isRead;

    @Schema(description = "通知时间")
    private LocalDateTime createTime;
}
