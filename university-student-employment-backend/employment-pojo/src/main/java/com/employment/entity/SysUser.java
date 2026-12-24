/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 系统用户表（RBAC）
 */
@Data
@TableName("sys_user")
public class SysUser {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String username;

    /** BCrypt 密文，禁止明文存储 */
    private String password;

    private int credentialVersion;

    private String recoveryCodeHash;

    /** STUDENT / COMPANY / ADMIN */
    private String roleKey;

    /** 1 正常 / 0 封禁 */
    private Integer status;

    private LocalDateTime createTime;
}
