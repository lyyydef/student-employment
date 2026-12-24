/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AccountResetRequest {
    public enum Status { PENDING, APPROVED, REJECTED, USED }

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Status status;
    private LocalDateTime requestedAt;
    private Long handledBy;
    private LocalDateTime handledAt;
    private String handlingNote;
    private String codeHash;
    private LocalDateTime expiresAt;
    private Integer credentialVersion;
}
