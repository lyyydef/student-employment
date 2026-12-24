/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.employment.common.constant.ResultCode;
import com.employment.common.enums.RoleKey;
import com.employment.common.exception.BusinessException;
import com.employment.config.FixedWindowRateLimiter;
import com.employment.entity.AccountPhone;
import com.employment.entity.SysUser;
import com.employment.mapper.AccountPhoneMapper;
import com.employment.mapper.SysUserMapper;
import com.employment.security.LoginUser;
import com.employment.sms.SmsCodes;
import com.employment.vo.LoginVO;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.regex.Pattern;

@Service
public class PhoneAuthService {

    public static final String PHONE_PATTERN = "(?:\\+86)?1[3-9][0-9]{9}";
    private static final Pattern PHONE_INPUT = Pattern.compile(PHONE_PATTERN);
    private static final String PASSWORD_ERROR = "手机号或密码错误";
    private static final String ACCOUNT_PASSWORD_ERROR = "账号或密码错误";

    private final AccountPhoneMapper phones;
    private final SysUserMapper users;
    private final AuthService auth;
    private final PasswordEncoder passwords;
    private final SmsCodes codes;
    private final FixedWindowRateLimiter limiter;
    private final String dummyPasswordHash;

    public PhoneAuthService(AccountPhoneMapper phones, SysUserMapper users, AuthService auth,
                            PasswordEncoder passwords, SmsCodes codes, FixedWindowRateLimiter limiter) {
        this.phones = phones;
        this.users = users;
        this.auth = auth;
        this.passwords = passwords;
        this.codes = codes;
        this.limiter = limiter;
        this.dummyPasswordHash = passwords.encode(java.util.UUID.randomUUID().toString());
    }

    public LoginVO passwordLogin(String input, String password) {
        return passwordLogin(input, password, PASSWORD_ERROR);
    }

    public LoginVO accountPasswordLogin(String input, String password) {
        String account = input.strip();
        if (PHONE_INPUT.matcher(account).matches() && (account.startsWith("+86")
                || !users.exists(Wrappers.<SysUser>lambdaQuery().eq(SysUser::getUsername, account)))) {
            return passwordLogin(account, password, ACCOUNT_PASSWORD_ERROR);
        }
        return auth.loginWithPassword(account, password, ACCOUNT_PASSWORD_ERROR);
    }

    private LoginVO passwordLogin(String input, String password, String failureMessage) {
        SysUser user = userByPhone(normalize(input), false);
        if (!eligible(user)) {
            passwords.matches(password, dummyPasswordHash);
            throw new BusinessException(ResultCode.UNAUTHORIZED, failureMessage);
        }
        return auth.loginWithPassword(user.getUsername(), password, failureMessage);
    }

    public Delivery sendLoginCode(String input, String localPreviewKey) {
        String phone = normalize(input);
        String previewCode = codes.send(SmsCodes.Key.login(phone), eligible(userByPhone(phone, true)), localPreviewKey);
        return new Delivery(codes.channel(), previewCode);
    }

    public LoginVO smsLogin(String input, String code) {
        String phone = normalize(input);
        if (!codes.consume(SmsCodes.Key.login(phone), code)) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "验证码无效或已过期");
        }
        SysUser user = userByPhone(phone, true);
        if (!eligible(user)) {
            throw new BusinessException(ResultCode.UNAUTHORIZED, "验证码无效或已过期");
        }
        return auth.buildLoginVO(user.getId(), user.getUsername(), user.getRoleKey(), user.getCredentialVersion());
    }

    public Binding binding(long userId) {
        requireEligible(userId);
        AccountPhone existing = phones.selectById(userId);
        boolean smsVerified = existing != null;
        if (!smsVerified) existing = phones.selectPasswordPhoneByUser(userId);
        String masked = null;
        if (existing != null) {
            String number = existing.getPhone();
            masked = number.substring(0, 3) + "****" + number.substring(7);
        }
        return new Binding(masked, smsAvailable(), smsVerified);
    }

    public boolean smsAvailable() {
        return codes.available();
    }

    public Delivery sendBindingCode(long userId, String input, String localPreviewKey) {
        requireEligible(userId);
        if (!limiter.tryAcquire("sms:bind:" + userId, 3)) {
            throw new BusinessException(ResultCode.TOO_MANY_REQUESTS, "验证码请求过于频繁，请稍后再试");
        }
        String phone = normalize(input);
        requireAvailableBinding(userId, phone);
        String previewCode = codes.send(SmsCodes.Key.bind(phone, userId), true, localPreviewKey);
        return new Delivery(codes.channel(), previewCode);
    }

    // Lock the availability checks in both phone tables through the insert.
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public Binding bind(long userId, String input, String code, String password) {
        SysUser user = requireEligible(userId);
        if (!limiter.tryAcquire("password:bind:" + userId, 10)) {
            throw new BusinessException(ResultCode.TOO_MANY_REQUESTS, "尝试过于频繁，请稍后再试");
        }
        if (!passwords.matches(password, user.getPassword())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "当前密码错误");
        }
        String phone = normalize(input);
        requireAvailableBinding(userId, phone);
        if (code != null && !codes.consume(SmsCodes.Key.bind(phone, userId), code)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "验证码无效或已过期");
        }
        AccountPhone binding = new AccountPhone();
        binding.setUserId(userId);
        binding.setPhone(phone);
        try {
            if (code == null) phones.insertPasswordPhone(binding);
            else phones.insert(binding);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ResultCode.CONFLICT, "账号或手机号已绑定");
        } catch (PessimisticLockingFailureException e) {
            throw new BusinessException(ResultCode.CONFLICT, "绑定状态已变化，请稍后重试");
        }
        return binding(userId);
    }

    private void requireAvailableBinding(long userId, String phone) {
        if (phones.selectById(userId) != null || findPhone(phone) != null
                || phones.selectPasswordPhoneByUser(userId) != null || phones.selectPasswordPhone(phone) != null) {
            throw new BusinessException(ResultCode.CONFLICT, "账号或手机号已绑定");
        }
    }

    private AccountPhone findPhone(String phone) {
        return phones.selectOne(Wrappers.<AccountPhone>lambdaQuery().eq(AccountPhone::getPhone, phone));
    }

    private SysUser userByPhone(String phone, boolean requireSmsVerification) {
        AccountPhone binding = findPhone(phone);
        if (binding == null && !requireSmsVerification) binding = phones.selectPasswordPhone(phone);
        return binding == null ? null : users.selectById(binding.getUserId());
    }

    private SysUser requireEligible(long userId) {
        SysUser user = users.selectById(userId);
        if (!eligible(user)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "当前账号无法使用手机号登录");
        }
        return user;
    }

    private static boolean eligible(SysUser user) {
        return user != null && LoginUser.statusEnabled(user.getStatus())
                && (RoleKey.STUDENT.name().equals(user.getRoleKey()) || RoleKey.COMPANY.name().equals(user.getRoleKey()));
    }

    private static String normalize(String input) {
        return input.startsWith("+86") ? input.substring(3) : input;
    }

    public record Binding(String maskedPhone, boolean smsAvailable, boolean smsVerified) { }
    public record Delivery(String channel, @JsonInclude(JsonInclude.Include.NON_NULL) String previewCode) { }
}
