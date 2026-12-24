/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 投递状态流转日志表（审计）
 */
@Data
@TableName("application_status_log")
public class ApplicationStatusLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long applicationId;

    private String fromStatus;

    private String toStatus;

    private Long operatorId;

    private String operatorRole;

    private String reason;

    private LocalDateTime createTime;
}
