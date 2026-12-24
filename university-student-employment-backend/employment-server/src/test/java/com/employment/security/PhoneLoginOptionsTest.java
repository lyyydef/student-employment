/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.security;

import com.employment.controller.PhoneAuthController;
import com.employment.service.PhoneAuthService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PhoneLoginOptionsTest {
    @Test
    void loginOptionsReturnOnlyWhetherSmsIsAvailable() throws Exception {
        var service = mock(PhoneAuthService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new PhoneAuthController(service)).build();
        when(service.smsAvailable()).thenReturn(false, true);

        mvc.perform(get("/api/v1/auth/login/options"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.smsAvailable").value(false));
        mvc.perform(get("/api/v1/auth/login/options"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.smsAvailable").value(true))
                .andExpect(jsonPath("$.data.channel").doesNotExist())
                .andExpect(jsonPath("$.data.previewCode").doesNotExist());
    }
}
