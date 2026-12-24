/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.common.exception.BusinessException;
import com.employment.config.StatisticsCacheEvictor;
import com.employment.mapper.CompanyMapper;
import com.employment.mapper.SysUserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class AdminUserStatusTest extends DatabaseServiceFixture {
    private AdminService accountAdmin;

    @Override
    boolean mysql() {
        return false;
    }

    @BeforeEach
    void addAccounts() {
        jdbc.update("""
                INSERT INTO sys_user (id, username, password, role_key, status) VALUES
                    (1, 'student', 'unused', 'STUDENT', 1),
                    (2, 'student2', 'unused', 'STUDENT', 0),
                    (3, 'company', 'unused', 'COMPANY', 1),
                    (50, 'second-admin', 'unused', 'ADMIN', 1),
                    (99, 'operator', 'unused', 'ADMIN', 1)
                """);
        session.getConfiguration().addMapper(SysUserMapper.class);
        accountAdmin = proxy(new AdminService(mock(CompanyMapper.class), session.getMapper(SysUserMapper.class),
                mock(JobService.class), mock(CompanyService.class), outbox, mock(StatisticsCacheEvictor.class)));
    }

    @Test
    void changesOnlyApplicableAccountsAndNotifiesEachChangedAccountOnce() {
        assertThat(accountAdmin.updateUsersStatus(List.of(1L, 2L, 3L, 3L), 0, 99L)).isEqualTo(2);
        assertThat(accountAdmin.updateUsersStatus(List.of(1L, 2L, 3L), 0, 99L)).isZero();
        assertThat(count("SELECT COUNT(*) FROM sys_user WHERE status=0")).isEqualTo(3);
        assertThat(outbox.dueEvents()).hasSize(2);

        assertThat(accountAdmin.updateUsersStatus(List.of(1L, 2L, 3L), 1, 99L)).isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM sys_user WHERE status=0")).isZero();
        assertThat(outbox.dueEvents()).hasSize(5);
    }

    @Test
    void rejectsTheWholeBatchIfATargetIsProtectedOrMissing() {
        for (long target : List.of(50L, 99L, 100L)) {
            assertThatThrownBy(() -> accountAdmin.updateUsersStatus(List.of(1L, target), 0, 99L))
                    .isInstanceOf(BusinessException.class);
        }
        assertThat(count("SELECT status FROM sys_user WHERE id=1")).isEqualTo(1);
        assertThat(outbox.dueEvents()).isEmpty();
    }
}
