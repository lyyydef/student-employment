/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.employment.entity.Company;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface CompanyMapper extends BaseMapper<Company> {
    @Select("SELECT audit_status FROM company WHERE id = #{id} FOR UPDATE")
    String selectAuditStatusForUpdate(@Param("id") Long id);
}
