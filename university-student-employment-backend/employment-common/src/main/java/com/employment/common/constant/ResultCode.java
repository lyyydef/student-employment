/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.common.constant;

/**
 * 统一错误码（方案 V7 第五章）
 */
public final class ResultCode {

    private ResultCode() {
    }

    public static final int SUCCESS = 200;
    public static final int BAD_REQUEST = 400;
    public static final int UNAUTHORIZED = 401;
    public static final int FORBIDDEN = 403;
    public static final int NOT_FOUND = 404;
    public static final int METHOD_NOT_ALLOWED = 405;
    public static final int CONFLICT = 409;
    public static final int TOO_MANY_REQUESTS = 429;
    public static final int INTERNAL_ERROR = 500;

    // 业务错误码
    public static final int DAILY_LIMIT_EXCEEDED = 1001; // 每日投递限额已满
    public static final int COOLDOWN_NOT_EXPIRED = 1002; // 冷却期内不可重复投递
    public static final int INTERVIEW_TIMEOUT = 1003;    // 面试邀约已超时
    public static final int OFFER_TIMEOUT = 1005;        // Offer 确认已超时
    public static final int ILLEGAL_STATE = 1004;        // 当前状态不允许该操作
}