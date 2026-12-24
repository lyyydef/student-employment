/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI / Knife4j 文档配置
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("大学生就业服务平台 API 文档")
                        .description("高校学生就业服务平台，提供职位浏览、简历投递、面试管理、企业审核等功能。")
                        .version("1.0.0")
                        .contact(new Contact()
                                .name("lyyydef")
                                .url("https://github.com/lyyydef/student-employment"))
                        .license(new License()
                                .name("AGPL-3.0-only")
                                .url("https://www.gnu.org/licenses/agpl-3.0.html")));
    }
}