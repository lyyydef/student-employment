/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.config.FixedWindowRateLimiter;
import com.employment.entity.AccountPhone;
import com.employment.entity.SysUser;
import com.employment.mapper.AccountPhoneMapper;
import com.employment.mapper.SysUserMapper;
import com.employment.sms.SmsCodes;
import com.employment.vo.LoginVO;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AccountPasswordLoginTest {
    private static final String PHONE = "13800129999";
    private static final String PASSWORD = "demo-password";
    private static final String ERROR = "账号或密码错误";
    private final AccountPhoneMapper phones = mock(AccountPhoneMapper.class);
    private final SysUserMapper users = mock(SysUserMapper.class);
    private final AuthService auth = mock(AuthService.class);
    private final PhoneAuthService service = new PhoneAuthService(phones, users, auth,
            mock(PasswordEncoder.class), mock(SmsCodes.class), new FixedWindowRateLimiter());

    @Test
    void acceptsOrdinaryUsernameAndTrimsTheInput() {
        LoginVO signedIn = LoginVO.builder().build();
        when(auth.loginWithPassword("student1", PASSWORD, ERROR)).thenReturn(signedIn);

        assertThat(service.accountPasswordLogin(" student1 ", PASSWORD)).isSameAs(signedIn);
        verifyNoInteractions(phones, users);
    }

    @Test
    void usesBoundPhoneWhenThereIsNoMatchingUsername() {
        LoginVO signedIn = configureBoundPhone();

        assertThat(service.accountPasswordLogin(PHONE, PASSWORD)).isSameAs(signedIn);
        verify(users).exists(any());
    }

    @Test
    void preservesNumericUsernameAndSupportsExplicitPhoneOnCollision() {
        LoginVO signedInByPhone = configureBoundPhone();
        LoginVO signedInByUsername = LoginVO.builder().build();
        when(users.exists(any())).thenReturn(true);
        when(auth.loginWithPassword(PHONE, PASSWORD, ERROR)).thenReturn(signedInByUsername);

        assertThat(service.accountPasswordLogin(PHONE, PASSWORD)).isSameAs(signedInByUsername);
        verifyNoInteractions(phones);
        assertThat(service.accountPasswordLogin("+86" + PHONE, PASSWORD)).isSameAs(signedInByPhone);
    }

    private LoginVO configureBoundPhone() {
        AccountPhone binding = new AccountPhone();
        binding.setUserId(9L);
        binding.setPhone(PHONE);
        when(phones.selectOne(any())).thenReturn(binding);
        SysUser user = new SysUser();
        user.setUsername("phone_owner");
        user.setRoleKey("STUDENT");
        user.setStatus(1);
        when(users.selectById(9L)).thenReturn(user);
        LoginVO signedIn = LoginVO.builder().build();
        when(auth.loginWithPassword("phone_owner", PASSWORD, ERROR)).thenReturn(signedIn);
        return signedIn;
    }
}
