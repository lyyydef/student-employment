/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.config;

import com.employment.security.JwtAuthenticationFilter;
import com.employment.security.RestAccessDeniedHandler;
import com.employment.security.RestAuthenticationEntryPoint;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Spring Security 配置：
 * - 无状态 + JWT，CSRF 关闭（前后端分离）
 * - 公开接口：登录/注册/职位浏览/公告/文件下载校验放行由业务鉴权处理
 * - 其余接口全部需要认证，角色权限用 @PreAuthorize 细化
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final RestAuthenticationEntryPoint authenticationEntryPoint;
    private final RestAccessDeniedHandler accessDeniedHandler;

    @Bean
    public PasswordEncoder passwordEncoder() {
        // 方案要求：Spring Security 默认 BCrypt，禁止明文存储
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http.csrf(csrf -> csrf.disable())
            .cors(cors -> {})
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            /**
             * ⚠️ 异步请求放行（AI 流式端点必需）
             *
             * AI 三端点用 StreamingResponseBody 推流，会触发一次 Servlet 异步再派发
             * （ASYNC dispatch）。Spring Security 6 默认 shouldFilterAllDispatcherTypes=true，
             * 会对 ASYNC/ERROR 派发**再走一遍完整过滤链与授权**；而本项目是 STATELESS，
             * 再派发时 SecurityContextHolder 已被清空、JWT 过滤器又不会重放，
             * 于是 anyRequest().authenticated() 判定为未认证 → AccessDeniedException。
             *
             * 实测症状很有迷惑性：HTTP 200 + 正确响应头，但**响应体 0 字节**、
             * 连接被提前掐断（curl 报 transfer closed with outstanding read data remaining）。
             *
             * 放行 ASYNC/ERROR 是官方推荐做法：安全校验已在首次 REQUEST 派发时完成，
             * 再派发只是同一次请求的延续，不需要也不应该二次鉴权。
             */
            .authorizeHttpRequests(auth -> auth
                .shouldFilterAllDispatcherTypes(false)
                // Swagger / OpenAPI / Knife4j 文档
                .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html",
                                 "/doc.html", "/webjars/**").permitAll()
                // 认证接口
                .requestMatchers("/api/v1/auth/login", "/api/v1/auth/register", "/api/v1/auth/refresh").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/auth/login/options").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/help").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/companies/*/profile").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/login/phone", "/api/v1/auth/login/password",
                        "/api/v1/auth/login/sms", "/api/v1/auth/login/sms/code",
                        "/api/v1/auth/password/request-reset", "/api/v1/auth/password/reset").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/demo-sms/session", "/api/v1/demo-sms/pair").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/demo-sms/session", "/api/v1/demo-sms/messages").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/jobs/match").authenticated()
                // 公开浏览：已审核职位 / 公告
                .requestMatchers(HttpMethod.GET, "/api/v1/jobs", "/api/v1/jobs/*", "/api/v1/announcements", "/api/v1/announcements/*").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/recruiting-events", "/api/v1/recruiting-events/*").permitAll()
                // 简历与资质文件统一由业务接口校验权限。
                .requestMatchers("/uploads/**").denyAll()
                // WebSocket 握手（token 在拦截器里校验）
                .requestMatchers("/ws/**").permitAll()
                // 管理员接口
                .requestMatchers("/api/v1/teacher/**").hasRole("TEACHER")
                .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                // 其余全部需要登录
                .anyRequest().authenticated())
            .exceptionHandling(eh -> eh
                .authenticationEntryPoint(authenticationEntryPoint)
                .accessDeniedHandler(accessDeniedHandler))
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
