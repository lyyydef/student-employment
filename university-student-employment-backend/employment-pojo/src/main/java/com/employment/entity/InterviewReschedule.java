/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("interview_reschedule_request")
public class InterviewReschedule {
    public enum Status { PENDING, APPROVED, REJECTED, EXPIRED }

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long interviewId;
    private Long studentUserId;
    private LocalDateTime originalTime;
    private LocalDateTime proposedTime;
    private String reason;
    private Status status;
    private LocalDateTime createdAt;
    private LocalDateTime decidedAt;
    private Long decidedBy;
    private String decisionNote;
}
