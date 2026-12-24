/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.common.exception;

/**
 * 乐观锁并发冲突异常：UPDATE 影响行数为 0 时抛出，映射为 409
 */
public class OptimisticLockConflictException extends RuntimeException {

    public OptimisticLockConflictException(String message) {
        super(message);
    }
}
