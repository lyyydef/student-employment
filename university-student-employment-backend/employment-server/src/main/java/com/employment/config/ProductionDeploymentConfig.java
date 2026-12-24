/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.config;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.employment.entity.SysUser;
import com.employment.mapper.SysUserMapper;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;

@Configuration(proxyBeanMethods = false)
@Profile("prod")
public class ProductionDeploymentConfig {
    public static final List<String> SEEDED_USERNAMES = List.of("admin", "student1", "company1", "company2");

    @Bean
    static BeanFactoryPostProcessor productionProfileGuard(Environment environment) {
        return factory -> {
            if (environment.matchesProfiles("dev | demo")
                    || !"never".equalsIgnoreCase(environment.getProperty("spring.sql.init.mode"))) {
                throw new IllegalStateException("Production requires an isolated profile and disabled SQL initialization");
            }
        };
    }

    @Bean
    SmartInitializingSingleton productionSeedAccountGuard(SysUserMapper users, PasswordEncoder passwords) {
        return () -> {
            var sampleAccounts = users.selectList(Wrappers.<SysUser>lambdaQuery()
                    .in(SysUser::getUsername, SEEDED_USERNAMES)
                    .eq(SysUser::getStatus, 1));
            if (sampleAccounts.stream().anyMatch(user -> passwords.matches("123456", user.getPassword()))) {
                throw new IllegalStateException("Disable or rotate seeded accounts before starting production");
            }
        };
    }
}
