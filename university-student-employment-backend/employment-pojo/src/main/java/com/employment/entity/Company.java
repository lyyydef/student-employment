/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

/**
 * 企业表（audit_status: PENDING/APPROVED/REJECTED，驳回可重提）
 *
 * ⚠️ 修复记录：原实现缺少 version 乐观锁字段，
 *   管理员审核（AdminService.auditCompany）与企业修改资料（CompanyService.update）
 *   可能并发写覆盖——管理员审核状态被企业资料修改覆盖，或反过来。
 *   Application/Job 实体已有 @Version，现对齐补齐。
 */
@Data
@TableName("company")
public class Company {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String companyName;

    private String industry;
    private String introduction;
    private String workplace;
    private String perks;

    /** 营业执照附件路径 */
    private String licenseUrl;

    private String auditStatus;

    private String rejectReason;

    @Version
    private Integer version;
}
