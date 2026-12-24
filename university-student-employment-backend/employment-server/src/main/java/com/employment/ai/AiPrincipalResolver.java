/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai;

import com.employment.security.LoginUser;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * 已登录主体（AI 模块自用，不污染安全模块）
 */
record AiPrincipal(Long userId, String roleKey) {
}

/**
 * 🎤 唯一认证对接点
 *
 * 本工程的 JWT 过滤器（JwtAuthenticationFilter）把自定义的
 * {@link LoginUser} 放进 SecurityContext，它的 {@code getUsername()} 返回的是
 * **用户名**（"student1"）而不是 ID。
 *
 * ⚠️ 开发文档 后端1.md 的参考实现只做了 `Long.parseLong(ud.getUsername())` 兜底，
 *    在本工程上会抛 NumberFormatException → userId 为 null →
 *    所有 AI 接口一律 400「AI 模块认证主体未适配」。
 *    这里必须**显式适配 LoginUser**，即文档中标注的第 ① 项 TODO。
 *    保留 Number 与 UserDetails 两个分支，是为了将来换认证实现时仍然可用。
 */
@Component
public class AiPrincipalResolver {

    private static final Set<String> ROLES = Set.of("STUDENT", "COMPANY", "ADMIN");

    public AiPrincipal resolve() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        Long userId = extractUserId(authentication.getPrincipal());
        String role = extractRole(authentication);
        return new AiPrincipal(userId, role);
    }

    /**
     * 从 principal 里取出用户 ID
     * ① 本工程：LoginUser.getUserId()（主路径）
     * ② 兼容：principal 本身是数字
     * ③ 兼容：标准 UserDetails 且 username 就是数字 ID
     */
    private Long extractUserId(Object principal) {
        if (principal instanceof LoginUser loginUser) {
            return loginUser.getUserId();
        }
        if (principal instanceof Number number) {
            return number.longValue();
        }
        if (principal instanceof UserDetails userDetails) {
            try {
                return Long.parseLong(userDetails.getUsername());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    /** 从 authorities 取角色（去掉 ROLE_ 前缀），只认三个业务角色 */
    private String extractRole(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .map(authority -> authority.replaceFirst("^ROLE_", ""))
                .filter(ROLES::contains)
                .findFirst()
                .orElse(null);
    }
}
