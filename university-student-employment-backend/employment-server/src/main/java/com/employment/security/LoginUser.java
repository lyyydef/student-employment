/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.security;

import com.employment.common.enums.UserStatus;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

/**
 * 认证主体：登录用户上下文（id、用户名、角色）
 */
@Getter
@AllArgsConstructor
public class LoginUser implements UserDetails {

    private final Long userId;
    private final String username;
    private final String password;
    private final String roleKey;
    private final boolean enabled;
    private final int credentialVersion;

    public LoginUser(Long userId, String username, String password, String roleKey, boolean enabled) {
        this(userId, username, password, roleKey, enabled, 0);
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + roleKey));
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    public boolean isAdmin() {
        return "ADMIN".equals(roleKey);
    }

    public boolean isCompany() {
        return "COMPANY".equals(roleKey);
    }

    public boolean isStudent() {
        return "STUDENT".equals(roleKey);
    }

    public static boolean statusEnabled(Integer status) {
        return status != null && status == UserStatus.ENABLED.getCode();
    }
}
