/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.employment.entity.Job;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import java.util.List;

public interface JobMapper extends BaseMapper<Job> {
    record Occupancy(Long jobId, Long taken) { }

    @Select("""
            <script>
            SELECT job_id, COUNT(*) AS taken FROM application
            WHERE status IN ('HIRED','OFFER_PENDING') AND job_id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            GROUP BY job_id
            </script>
            """)
    List<Occupancy> occupancy(@Param("ids") List<Long> ids);

    @Select("SELECT headcount FROM job WHERE id = #{id} FOR UPDATE")
    Integer lockHeadcount(@Param("id") Long id);

    @Select("SELECT id FROM application WHERE job_id = #{id} AND status IN ('HIRED','OFFER_PENDING') FOR UPDATE")
    List<Long> lockedReservations(@Param("id") Long id);
}
