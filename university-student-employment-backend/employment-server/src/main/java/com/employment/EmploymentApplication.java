/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 大学生就业平台启动类
 * 技术栈：Java 21 + Spring Boot 3.3 + MyBatis-Plus + Spring Security + JWT + WebSocket
 *
 * {@code @ConfigurationPropertiesScan} 用于发现 AI 网关的配置类
 * （com.employment.ai.config.AiProperties，前缀 ai.gateway）；
 * 不写也能生效（AiConfig 上有 @EnableConfigurationProperties 显式注册），
 * 这里保留是为了让"新增配置类自动被扫描到"，减少后续遗漏。
 */
@SpringBootApplication
@MapperScan("com.employment.mapper")
@ConfigurationPropertiesScan
@EnableScheduling
public class EmploymentApplication {

    public static void main(String[] args) {
        SpringApplication.run(EmploymentApplication.class, args);
    }
}