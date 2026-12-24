/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.common.enums;

/**
 * 面试记录状态（interview_record 一轮一条记录）
 * PENDING_CONFIRM 待学生确认 -> CONFIRMED 已确认 -> PASSED 通过 / FAILED 淘汰
 */
public enum InterviewStatus {

    PENDING_CONFIRM("待确认邀约"),
    CONFIRMED("已确认"),
    PASSED("通过"),
    FAILED("淘汰"),
    EXPIRED("已超时");

    private final String desc;

    InterviewStatus(String desc) {
        this.desc = desc;
    }

    public String getDesc() {
        return desc;
    }

    /** 面试轮次中文名 */
    public static String roundName(int round) {
        return switch (round) {
            case 1 -> "初试";
            case 2 -> "复试";
            case 3 -> "终面";
            default -> "第" + round + "轮";
        };
    }
}
