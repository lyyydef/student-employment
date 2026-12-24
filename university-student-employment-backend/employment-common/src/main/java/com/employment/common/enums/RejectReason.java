/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.common.enums;

/**
 * 拒绝/失效原因枚举（方案 V7 第四章）
 */
public enum RejectReason {

    STUDENT_WITHDRAWN("学生撤回"),
    STUDENT_REJECTED("学生拒绝"),
    COMPANY_SCREENING_REJECTED("简历筛选未通过"),
    COMPANY_ELIMINATED("企业淘汰"),
    INTERVIEW_CONFIRM_TIMEOUT("超时未确认面试"),
    COMPANY_FEEDBACK_TIMEOUT("企业超时未反馈"),
    OFFER_CONFIRM_TIMEOUT("超时未确认Offer"),
    NOT_VIEWED_TIMEOUT("未查看超时"),
    VIEWED_NO_INVITE_TIMEOUT("已查看未邀约超时");

    private final String desc;

    RejectReason(String desc) {
        this.desc = desc;
    }

    public String getDesc() {
        return desc;
    }
}
