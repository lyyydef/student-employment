/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.state;

import com.employment.common.enums.ApplicationStatus;
import com.employment.common.enums.RejectReason;
import com.employment.common.exception.BusinessException;
import com.employment.entity.Application;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * 状态模式单元测试（P2）
 * 覆盖：状态流转合法性、终态不可变、异常状态路径
 */
@DisplayName("状态模式测试")
class StateFactoryTest {

    // === 正向：SUBMITTED 状态流转 ===

    @Test
    @DisplayName("SUBMITTED → WITHDRAWN（学生撤回）")
    void submittedWithdraw() {
        Application app = createApp("SUBMITTED");
        StateFactory.of(app).withdraw(app);
        assertThat(app.getStatus()).isEqualTo("WITHDRAWN");
        assertThat(app.getRejectReason()).isEqualTo(RejectReason.STUDENT_WITHDRAWN.name());
    }

    @Test
    @DisplayName("SUBMITTED → VIEWED（企业查看）")
    void submittedView() {
        Application app = createApp("SUBMITTED");
        StateFactory.of(app).view(app);
        assertThat(app.getStatus()).isEqualTo("VIEWED");
    }

    @Test
    @DisplayName("SUBMITTED → EXPIRED（超时失效）")
    void submittedExpire() {
        Application app = createApp("SUBMITTED");
        StateFactory.of(app).expire(app);
        assertThat(app.getStatus()).isEqualTo("EXPIRED");
        assertThat(app.getRejectReason()).isEqualTo(RejectReason.NOT_VIEWED_TIMEOUT.name());
    }

    // === 正向：VIEWED 状态流转 ===

    @Test
    @DisplayName("VIEWED → WITHDRAWN（学生撤回）")
    void viewedWithdraw() {
        Application app = createApp("VIEWED");
        StateFactory.of(app).withdraw(app);
        assertThat(app.getStatus()).isEqualTo("WITHDRAWN");
    }

    @Test
    @DisplayName("VIEWED → EXPIRED（30天未邀约超时）")
    void viewedExpire() {
        Application app = createApp("VIEWED");
        StateFactory.of(app).expire(app);
        assertThat(app.getStatus()).isEqualTo("EXPIRED");
        assertThat(app.getRejectReason()).isEqualTo(RejectReason.VIEWED_NO_INVITE_TIMEOUT.name());
    }

    @Test
    @DisplayName("VIEWED 不可再次查看")
    void viewedViewFails() {
        Application app = createApp("VIEWED");
        assertThatThrownBy(() -> StateFactory.of(app).view(app))
                .isInstanceOf(BusinessException.class);
    }

    // === 正向：OFFER_PENDING 状态流转 ===

    @Test
    @DisplayName("OFFER_PENDING → HIRED（接受Offer）")
    void offerPendingAccept() {
        Application app = createApp("OFFER_PENDING");
        StateFactory.of(app).confirmOffer(app, true);
        assertThat(app.getStatus()).isEqualTo("HIRED");
        assertThat(app.getRejectReason()).isNull();
    }

    @Test
    @DisplayName("OFFER_PENDING → REJECTED（拒绝Offer）")
    void offerPendingReject() {
        Application app = createApp("OFFER_PENDING");
        StateFactory.of(app).confirmOffer(app, false);
        assertThat(app.getStatus()).isEqualTo("REJECTED");
        assertThat(app.getRejectReason()).isEqualTo(RejectReason.STUDENT_REJECTED.name());
    }

    @Test
    @DisplayName("OFFER_PENDING → REJECTED（超时）")
    void offerPendingExpire() {
        Application app = createApp("OFFER_PENDING");
        StateFactory.of(app).expire(app);
        assertThat(app.getStatus()).isEqualTo("REJECTED");
        assertThat(app.getRejectReason()).isEqualTo(RejectReason.OFFER_CONFIRM_TIMEOUT.name());
    }

    // === 负向：终态拒绝所有操作 ===

    @ParameterizedTest
    @EnumSource(value = ApplicationStatus.class, names = {"HIRED", "REJECTED", "WITHDRAWN", "EXPIRED"})
    @DisplayName("终态不允许任何流转")
    void terminalStateRejectsAllOperations(ApplicationStatus status) {
        Application app = createApp(status.name());
        ApplicationState state = StateFactory.of(app);

        assertThatThrownBy(() -> state.withdraw(app))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> state.view(app))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> state.expire(app))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> state.confirmOffer(app, true))
                .isInstanceOf(BusinessException.class);
    }

    // === 边界：INTERVIEWING 不可撤回 ===

    @Test
    @DisplayName("INTERVIEWING 不可撤回")
    void interviewingCannotWithdraw() {
        Application app = createApp("INTERVIEWING");
        assertThatThrownBy(() -> StateFactory.of(app).withdraw(app))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("面试中不可撤回");
    }

    @Test
    @DisplayName("INTERVIEWING 查看幂等")
    void interviewingViewIdempotent() {
        Application app = createApp("INTERVIEWING");
        assertDoesNotThrow(() -> StateFactory.of(app).view(app));
        assertThat(app.getStatus()).isEqualTo("INTERVIEWING");
    }

    // === 其它负面路径 ===

    @Test
    @DisplayName("null Application 抛出 IllegalArgumentException")
    void nullApplication() {
        assertThatThrownBy(() -> StateFactory.of(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("null Status 抛出 IllegalArgumentException")
    void nullStatus() {
        Application app = new Application();
        app.setId(1L);
        assertThatThrownBy(() -> StateFactory.of(app))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("SUBMITTED 不能 confirmOffer")
    void submittedCannotConfirmOffer() {
        Application app = createApp("SUBMITTED");
        assertThatThrownBy(() -> StateFactory.of(app).confirmOffer(app, true))
                .isInstanceOf(BusinessException.class);
    }

    private Application createApp(String status) {
        Application app = new Application();
        app.setId(1L);
        app.setStatus(status);
        app.setStudentId(1L);
        app.setJobId(1L);
        return app;
    }
}