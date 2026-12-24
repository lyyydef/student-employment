/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 面试记录表（一轮一条记录：企业发起新轮次时 INSERT 新行，旧行状态置为已结束）
 */
@Data
@TableName("interview_record")
public class InterviewRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long applicationId;

    /** 轮次：1 初试 / 2 复试 / 3 终面 */
    private Integer round;

    /** PENDING_CONFIRM / CONFIRMED / PASSED / FAILED / EXPIRED */
    private String status;

    /** 约定面试时间 */
    private LocalDateTime interviewTime;

    private String alternativeTimes;

    /** 面试地点 */
    private String location;

    private LocalDateTime inviteTime;

    private LocalDateTime confirmTime;

    private LocalDateTime feedbackTime;
    private String rejectionNote;
    private String evaluation;

    @Version
    private Integer version;
}
