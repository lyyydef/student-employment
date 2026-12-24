/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import java.time.LocalDate;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 职位表（version 乐观锁；audit_status 单级审核 + 驳回重提）
 */
@Data
@TableName("job")
public class Job {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long companyId;

    private String title;

    private String description;

    private String requirement;

    /** 薪资范围文本，如 10k-15k */
    private String salary;

    /** 期望专业（用于 P1 智能匹配） */
    private String major;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String city;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String address;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String jobType;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String education;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer graduationYear;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer headcount;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer daysPerWeek;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer internMonths;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDate deadline;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String benefits;

    private String auditStatus;

    private String rejectReason;

    @Version
    private Integer version;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
