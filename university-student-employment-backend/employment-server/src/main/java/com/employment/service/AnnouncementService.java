/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.employment.common.constant.ResultCode;
import com.employment.common.exception.BusinessException;
import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.util.PageUtils;
import com.employment.dto.AnnouncementRequest;
import com.employment.entity.Announcement;
import com.employment.mapper.AnnouncementMapper;
import com.employment.vo.AnnouncementVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 公告服务：管理员发布，全员可见
 */
@Service
@RequiredArgsConstructor
public class AnnouncementService {

    private final AnnouncementMapper announcementMapper;

    public PageResult<AnnouncementVO> page(PageQuery query) {
        LambdaQueryWrapper<Announcement> wrapper = new LambdaQueryWrapper<Announcement>()
                .orderByDesc(Announcement::getPublishTime);
        Page<Announcement> page = announcementMapper.selectPage(PageUtils.toPage(query), wrapper);
        List<AnnouncementVO> list = page.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(list, page.getTotal(), page.getCurrent(), page.getSize());
    }

    public AnnouncementVO detail(Long id) {
        Announcement announcement = announcementMapper.selectById(id);
        if (announcement == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "公告不存在");
        }
        return toVO(announcement);
    }

    public AnnouncementVO publish(AnnouncementRequest request, Long publisherId) {
        Announcement announcement = new Announcement();
        announcement.setTitle(request.getTitle());
        announcement.setContent(request.getContent());
        announcement.setPublisherId(publisherId);
        announcementMapper.insert(announcement);
        return toVO(announcement);
    }

    private AnnouncementVO toVO(Announcement announcement) {
        return AnnouncementVO.builder()
                .id(announcement.getId())
                .title(announcement.getTitle())
                .content(announcement.getContent())
                .publishTime(announcement.getPublishTime())
                .build();
    }
}