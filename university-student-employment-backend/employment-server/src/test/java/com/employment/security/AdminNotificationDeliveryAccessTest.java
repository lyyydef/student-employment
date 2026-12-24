/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.security;

import com.employment.common.exception.GlobalExceptionHandler;
import com.employment.common.result.PageResult;
import com.employment.config.SecurityConfig;
import com.employment.controller.AdminNotificationDeliveryController;
import com.employment.entity.NotificationOutbox.Status;
import com.employment.service.NotificationOutboxService;
import com.employment.vo.NotificationDeliveryVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringJUnitWebConfig(AdminNotificationDeliveryAccessTest.Config.class)
class AdminNotificationDeliveryAccessTest {
    private static final String PATH = "/api/v1/admin/notification-deliveries";
    @Autowired WebApplicationContext context;
    @Autowired NotificationOutboxService outbox;
    private MockMvc mvc;

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, AdminNotificationDeliveryController.class, GlobalExceptionHandler.class,
            RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class})
    static class Config {
        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
        @Bean JwtAuthenticationFilter jwtFilter() { return new JwtAuthenticationFilter(null, null, null); }
        @Bean UserDetailsService userDetailsService() { return mock(UserDetailsService.class); }
        @Bean NotificationOutboxService outbox() { return mock(NotificationOutboxService.class); }
    }

    @BeforeEach void setup() {
        reset(outbox);
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test void onlyAdministratorsCanListAndRetry() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH + "/1/retry")).andExpect(status().isUnauthorized());
        for (String role : List.of("STUDENT", "COMPANY")) {
            var principal = user(new LoginUser(2L, "test", null, role, true));
            mvc.perform(get(PATH).with(principal)).andExpect(status().isForbidden());
            mvc.perform(post(PATH + "/1/retry").with(principal)).andExpect(status().isForbidden());
        }
        verifyNoInteractions(outbox);
    }

    @Test void administratorCanFilterFailuresAndRetryWithOwnIdentity() throws Exception {
        var principal = user(new LoginUser(99L, "admin", null, "ADMIN", true));
        var failed = new NotificationDeliveryVO(1L, 2L, Status.DEAD_LETTER, 5, 0,
                null, null, null, null, "DB_WRITE_FAILED", null, null);
        var queued = new NotificationDeliveryVO(1L, 2L, Status.PENDING, 0, 1,
                null, null, null, null, "DB_WRITE_FAILED", 99L, null);
        when(outbox.page(any(), eq(Status.DEAD_LETTER))).thenReturn(PageResult.of(List.of(failed), 1, 1, 10));
        when(outbox.retry(1L, 99L)).thenReturn(queued);

        mvc.perform(get(PATH).param("status", "DEAD_LETTER").with(principal))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.list[0].status").value("DEAD_LETTER"))
                .andExpect(jsonPath("$.data.list[0].content").doesNotExist());
        mvc.perform(post(PATH + "/1/retry").with(principal))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.lastRetriedBy").value(99));
        mvc.perform(get(PATH).param("status", "INVALID").with(principal)).andExpect(status().isBadRequest());
    }
}
