/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.common.exception.BusinessException;
import com.employment.config.FixedWindowRateLimiter;
import com.employment.entity.AccountPhone;
import com.employment.entity.SysUser;
import com.employment.mapper.AccountPhoneMapper;
import com.employment.mapper.SysUserMapper;
import com.employment.sms.SmsCodes;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PhoneAuthServiceTest {
    @Test
    void smsOnlyUsesVerifiedNumbersEvenWhenTheProviderIsEnabled() {
        String phone = "19900000025";
        var phones = mock(AccountPhoneMapper.class);
        var users = mock(SysUserMapper.class);
        var auth = mock(AuthService.class);
        var codes = mock(SmsCodes.class);
        var service = new PhoneAuthService(phones, users, auth, mock(PasswordEncoder.class), codes,
                mock(FixedWindowRateLimiter.class));
        var binding = new AccountPhone();
        binding.setUserId(1L);
        binding.setPhone(phone);
        when(phones.selectPasswordPhone(phone)).thenReturn(binding);
        var user = new SysUser();
        user.setId(1L);
        user.setUsername("fixture");
        user.setRoleKey("STUDENT");
        user.setStatus(1);
        when(users.selectById(1L)).thenReturn(user);
        when(codes.available()).thenReturn(true);
        var loginCode = SmsCodes.Key.login(phone);
        when(codes.consume(loginCode, "123456")).thenReturn(true);

        service.passwordLogin(phone, "fixture-password");
        verify(auth).loginWithPassword("fixture", "fixture-password", "手机号或密码错误");
        service.sendLoginCode(phone, null);
        verify(codes).send(loginCode, false, null);
        assertThatThrownBy(() -> service.smsLogin(phone, "123456"))
                .isInstanceOf(BusinessException.class).hasMessage("验证码无效或已过期");

        when(phones.selectOne(any())).thenReturn(binding);
        service.sendLoginCode(phone, null);
        verify(codes).send(loginCode, true, null);
        service.smsLogin(phone, "123456");
        verify(auth).buildLoginVO(1L, "fixture", "STUDENT", 0);
    }
}
