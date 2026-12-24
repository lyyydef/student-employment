/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.employment.entity.Application;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

public interface ApplicationMapper extends BaseMapper<Application> {
    @org.apache.ibatis.annotations.Insert("""
            INSERT INTO offer_letter(application_id,candidate,employer,position_name,pay,workplace,starts_on,probation,instructions)
            SELECT a.id,COALESCE(NULLIF(s.real_name,''),u.username),c.company_name,j.title,
                   #{terms.pay},#{terms.workplace},#{terms.startsOn},#{terms.probation},#{terms.instructions}
            FROM application a JOIN student s ON a.student_id=s.id JOIN sys_user u ON s.user_id=u.id
            JOIN job j ON j.id=a.job_id JOIN company c ON c.id=j.company_id
            WHERE a.id=#{id} AND a.status='OFFER_PENDING'
            """)
    int issueLetter(@Param("id") Long id, @Param("terms") com.employment.dto.InterviewFeedbackRequest.Terms terms);

    @Select("""
            SELECT a.*
            FROM application a
            WHERE a.status = 'VIEWED'
              AND EXISTS (
                  SELECT 1
                  FROM application_status_log h
                  WHERE h.application_id = a.id
                    AND h.from_status = 'SUBMITTED'
                    AND h.to_status = 'VIEWED'
                    AND h.operator_role = 'COMPANY'
                    AND h.create_time >= a.create_time
                    AND h.create_time <= #{deadline}
              )
            """)
    List<Application> selectViewedBefore(@Param("deadline") LocalDateTime deadline);
}
