/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.employment.common.constant.ResultCode;
import com.employment.common.exception.BusinessException;
import com.employment.config.FixedWindowRateLimiter;
import com.employment.entity.SysUser;
import com.employment.mapper.SysUserMapper;
import com.employment.security.LoginUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

@Service
@RequiredArgsConstructor
public class AccountPasswordService {

    private final SysUserMapper users;
    private final PasswordEncoder passwords;
    private final FixedWindowRateLimiter limiter;

    public void change(LoginUser principal, String currentPassword, String newPassword) {
        SysUser user = requirePassword(principal, currentPassword);
        if (!replacePassword(user, newPassword)) {
            throw new BusinessException(ResultCode.CONFLICT, "账号状态已变化，请重新登录后再试");
        }
    }

    SysUser requirePassword(LoginUser principal, String currentPassword) {
        if (!limiter.tryAcquire("password:verify:" + principal.getUserId(), 10)) {
            throw new BusinessException(ResultCode.TOO_MANY_REQUESTS, "尝试过于频繁，请稍后再试");
        }
        SysUser user = users.selectById(principal.getUserId());
        if (user == null || !LoginUser.statusEnabled(user.getStatus())
                || user.getCredentialVersion() != principal.getCredentialVersion()) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "请重新登录");
        }
        if (!passwords.matches(currentPassword, user.getPassword())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "当前密码错误");
        }
        return user;
    }

    boolean replacePassword(SysUser user, String newPassword) {
        if (newPassword.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "新密码过长，请减少中文或特殊字符");
        }
        if (passwords.matches(newPassword, user.getPassword())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "新密码不能与当前密码相同");
        }
        if ("123456".equals(newPassword) && com.employment.config.ProductionDeploymentConfig
                .SEEDED_USERNAMES.contains(user.getUsername())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "请选择与系统初始密码不同的密码");
        }
        return users.update(null, currentAccount(user)
                .set(SysUser::getPassword, passwords.encode(newPassword))
                .set(SysUser::getCredentialVersion, user.getCredentialVersion() + 1)
                .set(SysUser::getRecoveryCodeHash, null)) == 1;
    }

    private static LambdaUpdateWrapper<SysUser> currentAccount(SysUser user) {
        return Wrappers.<SysUser>lambdaUpdate()
                .eq(SysUser::getId, user.getId())
                .eq(SysUser::getStatus, user.getStatus())
                .eq(SysUser::getCredentialVersion, user.getCredentialVersion());
    }

}
