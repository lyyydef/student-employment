/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.common.exception.BusinessException;
import com.employment.common.exception.OptimisticLockConflictException;
import com.employment.common.result.PageQuery;
import com.employment.dto.InterviewInviteRequest;
import com.employment.dto.InterviewFeedbackRequest;
import com.employment.dto.RescheduleDecisionRequest;
import com.employment.dto.RescheduleRequest;
import com.employment.entity.InterviewRecord;
import com.employment.entity.InterviewReschedule.Status;
import com.employment.mapper.*;
import com.employment.security.LoginUser;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Objects;

import static org.assertj.core.api.Assertions.*;

abstract class RecruitingWorkflowSupport extends DatabaseServiceFixture {
    private LoginUser student(Long id) { return new LoginUser(id, "student", null, "STUDENT", true); }
    private LoginUser company() { return new LoginUser(3L, "company", null, "COMPANY", true); }

    private InterviewRescheduleService reschedules() {
        session.getConfiguration().addMapper(InterviewRecordMapper.class);
        session.getConfiguration().addMapper(InterviewRescheduleMapper.class);
        return proxy(new InterviewRescheduleService(session.getMapper(InterviewRescheduleMapper.class),
                session.getMapper(InterviewRecordMapper.class), session.getMapper(ApplicationMapper.class),
                session.getMapper(JobMapper.class), students, session.getMapper(CompanyMapper.class), applications, outbox));
    }

    private InterviewRecord invite() {
        long applicationId = applications.apply(1L, 1L, create()).getId();
        applications.view(3L, applicationId);
        return interviews().invite(3L, applicationId, invitation());
    }

    private InterviewService interviews() {
        if (!session.getConfiguration().hasMapper(InterviewRecordMapper.class)) {
            session.getConfiguration().addMapper(InterviewRecordMapper.class);
        }
        return proxy(new InterviewService(session.getMapper(InterviewRecordMapper.class),
                session.getMapper(ApplicationMapper.class), session.getMapper(JobMapper.class),
                session.getMapper(CompanyMapper.class), students, outbox,
                new ApplicationStatusLogService(session.getMapper(ApplicationStatusLogMapper.class))));
    }

    private InterviewInviteRequest invitation() {
        var input = new InterviewInviteRequest();
        input.setInterviewTime(LocalDateTime.now().plusDays(1).withNano(0));
        input.setLocation("线上会议");
        return input;
    }

    @Test void onlyApprovedCompaniesCanCreateNewInterviewRounds() {
        var service = interviews();
        long applicationId = applications.apply(1L, 1L, create()).getId();
        applications.view(3L, applicationId);
        jdbc.update("UPDATE company SET audit_status='PENDING' WHERE id=1");
        assertThatThrownBy(() -> service.invite(3L, applicationId, invitation()))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo(403));
        assertThat(count("SELECT COUNT(*) FROM interview_record")).isZero();

        jdbc.update("UPDATE company SET audit_status='APPROVED' WHERE id=1");
        var record = service.invite(3L, applicationId, invitation());
        service.confirm(1L, record.getId());
        var feedback = new InterviewFeedbackRequest();
        feedback.setResult("PASS");
        feedback.setNextInterviewTime(LocalDateTime.now().plusDays(3).withNano(0));
        jdbc.update("UPDATE company SET audit_status='REJECTED' WHERE id=1");
        assertThatThrownBy(() -> service.feedback(3L, record.getId(), feedback))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo(403));
        assertThat(service.requireById(record.getId()).getStatus()).isEqualTo("CONFIRMED");
        assertThat(count("SELECT COUNT(*) FROM interview_record")).isEqualTo(1);

        jdbc.update("UPDATE company SET audit_status='APPROVED' WHERE id=1");
        service.feedback(3L, record.getId(), feedback);
        assertThat(count("SELECT COUNT(*) FROM interview_record")).isEqualTo(2);
    }

    private RescheduleRequest proposal(InterviewRecord interview) {
        return new RescheduleRequest(interview.getInterviewTime().plusDays(1), "课程时间冲突");
    }

    @Test void screeningRejectionPersistsReasonAndNotificationInOneTransaction() {
        long id = applications.apply(1L, 1L, create()).getId();
        applications.view(3L, id);
        var rejected = applications.rejectScreening(3L, id, " 经历方向不匹配 ");
        assertThat(rejected.getStatus()).isEqualTo("REJECTED");
        assertThat(rejected.getRejectReason()).isEqualTo("COMPANY_SCREENING_REJECTED");
        assertThat(jdbc.queryForObject("SELECT reason FROM application_status_log WHERE to_status='REJECTED'", String.class))
                .isEqualTo("经历方向不匹配");
        assertThat(count("SELECT COUNT(*) FROM notification_outbox WHERE user_id=1 AND content LIKE '%经历方向不匹配%'")).isEqualTo(1);
        assertThatThrownBy(() -> applications.rejectScreening(3L,id,"重复操作")).isInstanceOf(BusinessException.class);
    }

    @Test void screeningRejectionAndWithdrawalProduceOneTerminalTransition() throws Exception {
        long id = applications.apply(1L, 1L, create()).getId();
        var results = race(2, i -> i == 0 ? applications.rejectScreening(3L, id, "经筛选未通过") : applications.withdraw(1L, id));
        assertThat(results.stream().filter(Objects::isNull)).hasSize(1);
        assertThat(count("SELECT COUNT(*) FROM application_status_log WHERE to_status IN ('REJECTED','WITHDRAWN')")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM notification_outbox")).isEqualTo(2);
    }

    @Test void onlyReceivingCompanyCanRejectAndInterviewingApplicationIsProtected() {
        var service = reschedules();
        var interview = invite();
        jdbc.update("INSERT INTO company (user_id, company_name) VALUES (4, '其他企业')");
        assertThatThrownBy(() -> applications.rejectScreening(4L, interview.getApplicationId(), "测试"))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo(403));
        assertThatThrownBy(() -> applications.rejectScreening(3L, interview.getApplicationId(), "测试"))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo(409));
        assertThat(service.history(interview.getId(), company(), new PageQuery()).getList()).isEmpty();
    }

    @Test void originalTimeStaysUntilApprovalAndHistorySurvivesRepeatedRequests() {
        var service = reschedules();
        var interview = invite();
        var input = proposal(interview);
        var denied = service.request(interview.getId(), 1L, input);
        var mapper = session.getMapper(InterviewRecordMapper.class);
        assertThat(mapper.selectById(interview.getId()).getInterviewTime()).isEqualTo(interview.getInterviewTime());
        service.decide(denied.getId(), 3L, new RescheduleDecisionRequest(false, "本轮安排不便调整"));
        assertThat(mapper.selectById(interview.getId()).getInterviewTime()).isEqualTo(interview.getInterviewTime());

        var accepted = service.request(interview.getId(), 1L, input);
        service.decide(accepted.getId(), 3L, new RescheduleDecisionRequest(true, "可以"));
        var updated = mapper.selectById(interview.getId());
        assertThat(updated.getInterviewTime()).isEqualTo(input.proposedTime());
        assertThat(updated.getStatus()).isEqualTo("CONFIRMED");
        assertThat(updated.getRound()).isEqualTo(interview.getRound());
        assertThat(updated.getLocation()).isEqualTo("线上会议");
        assertThat(service.history(interview.getId(), student(1L), new PageQuery()).getList())
                .extracting(r -> r.getStatus()).containsExactly(Status.APPROVED, Status.REJECTED);
    }

    @Test void concurrentRequestAndApprovalEachSucceedOnlyOnce() throws Exception {
        var service = reschedules();
        var interview = invite();
        var input = proposal(interview);
        assertThat(race(5, i -> service.request(interview.getId(), 1L, input)).stream().filter(Objects::isNull)).hasSize(1);
        var pending = service.history(interview.getId(), company(), new PageQuery()).getList().getFirst();
        assertThat(race(5, i -> service.decide(pending.getId(), 3L, new RescheduleDecisionRequest(true, null)))
                .stream().filter(Objects::isNull)).hasSize(1);
        assertThat(count("SELECT COUNT(*) FROM interview_reschedule_request")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM notification_outbox WHERE content LIKE '%面试改期已通过%'")).isEqualTo(1);
    }

    @Test void otherStudentAndCompanyCannotReadOrMutateRequests() {
        var service = reschedules();
        var interview = invite();
        jdbc.update("INSERT INTO company (user_id, company_name) VALUES (4, '其他企业')");
        assertThatThrownBy(() -> service.request(interview.getId(), 2L, proposal(interview)))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo(403));
        var request = service.request(interview.getId(), 1L, proposal(interview));
        assertThatThrownBy(() -> service.decide(request.getId(), 4L, new RescheduleDecisionRequest(true, null)))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo(403));
        assertThatThrownBy(() -> service.history(interview.getId(), student(2L), new PageQuery()))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo(403));
    }

    @Test void expiredProposalCannotBeApprovedAndCanBeReplaced() {
        var service = reschedules();
        var interview = invite();
        var input = proposal(interview);
        var request = service.request(interview.getId(), 1L, input);
        jdbc.update("UPDATE interview_reschedule_request SET proposed_time=? WHERE id=?",
                LocalDateTime.now().minusHours(1), request.getId());
        assertThatThrownBy(() -> service.decide(request.getId(), 3L, new RescheduleDecisionRequest(true, null)))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.getCode()).isEqualTo(409));
        assertThat(service.history(interview.getId(), company(), new PageQuery()).getList().getFirst().getStatus())
                .isEqualTo(Status.EXPIRED);
        assertThat(service.request(interview.getId(), 1L, input).getStatus()).isEqualTo(Status.PENDING);
        assertThat(count("SELECT COUNT(*) FROM interview_reschedule_request WHERE status='EXPIRED'")).isEqualTo(1);
    }

    @Test void timeoutUsingOldScheduleCannotOverwriteApprovedReschedule() {
        var service = reschedules();
        var interview = invite();
        var stale = applications.requireById(interview.getApplicationId());
        var request = service.request(interview.getId(), 1L, proposal(interview));
        service.decide(request.getId(), 3L, new RescheduleDecisionRequest(true, null));

        assertThatThrownBy(() -> applications.processTimeout(stale, 0L)).isInstanceOf(OptimisticLockConflictException.class);
        assertThat(applications.requireById(stale.getId()).getStatus()).isEqualTo("INTERVIEWING");
    }
}
