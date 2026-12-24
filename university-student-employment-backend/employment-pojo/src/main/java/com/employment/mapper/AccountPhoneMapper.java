/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.employment.entity.AccountPhone;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;

public interface AccountPhoneMapper extends BaseMapper<AccountPhone> {
    @Select("SELECT user_id, phone FROM account_password_phone WHERE user_id = #{userId}")
    AccountPhone selectPasswordPhoneByUser(long userId);

    @Select("SELECT user_id, phone FROM account_password_phone WHERE phone = #{phone}")
    AccountPhone selectPasswordPhone(String phone);

    @Insert("INSERT INTO account_password_phone (user_id, phone) VALUES (#{userId}, #{phone})")
    int insertPasswordPhone(AccountPhone phone);
}
