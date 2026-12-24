/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.common.enums;

/**
 * 角色（RBAC，存于 sys_user.role_key）
 */
public enum RoleKey {

    STUDENT("学生"),
    COMPANY("企业"),
    TEACHER("就业指导老师"),
    ADMIN("管理员");

    private final String desc;

    RoleKey(String desc) {
        this.desc = desc;
    }

    public String getDesc() {
        return desc;
    }
}
