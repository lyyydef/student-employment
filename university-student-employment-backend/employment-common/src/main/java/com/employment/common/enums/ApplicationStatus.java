/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.common.enums;

/**
 * 投递主状态（方案 V7 第四章）
 * INTERVIEWING 为复合状态（P1 内部嵌套 初试/复试/终面）
 */
public enum ApplicationStatus {

    SUBMITTED("已投递"),
    VIEWED("已查看"),
    INTERVIEWING("面试中"),
    OFFER_PENDING("待确认Offer"),
    HIRED("已录用"),
    REJECTED("已拒绝"),
    WITHDRAWN("已撤回"),
    EXPIRED("已失效");

    private final String desc;

    ApplicationStatus(String desc) {
        this.desc = desc;
    }

    public String getDesc() {
        return desc;
    }

    /**
     * 终态：不允许任何业务流转
     */
    public static boolean isTerminal(String status) {
        return REJECTED.name().equals(status)
                || WITHDRAWN.name().equals(status)
                || EXPIRED.name().equals(status)
                || HIRED.name().equals(status);
    }
}
