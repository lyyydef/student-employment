/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 投递表（version 乐观锁；三层防重：业务校验 + 乐观锁 + 普通索引）
 */
@Data
@TableName("application")
public class Application {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long jobId;

    private Long studentId;

    private Long resumeId;

    /** 主状态：SUBMITTED/VIEWED/INTERVIEWING/OFFER_PENDING/HIRED/REJECTED/WITHDRAWN/EXPIRED */
    private String status;

    private String rejectReason;

    @Version
    private Integer version;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
