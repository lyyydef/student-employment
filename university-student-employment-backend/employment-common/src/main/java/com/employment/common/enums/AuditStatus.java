/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.common.enums;

/**
 * 审核状态（企业资质 / 职位信息，单级审核 + 驳回重提）
 */
public enum AuditStatus {

    PENDING("待审核"),
    APPROVED("已通过"),
    REJECTED("已驳回"),
    CLOSED("已停止招聘");

    private final String desc;

    AuditStatus(String desc) {
        this.desc = desc;
    }

    public String getDesc() {
        return desc;
    }
}
