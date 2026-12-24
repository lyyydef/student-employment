/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.employment.common.constant.ResultCode;
import com.employment.common.exception.BusinessException;
import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.util.PageUtils;
import com.employment.entity.Notification;
import com.employment.mapper.NotificationMapper;
import com.employment.vo.NotificationVO;
import com.employment.ws.NotificationWebSocketHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;

/** 已落库通知的读取、已读状态及 WebSocket 提示。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationMapper notificationMapper;
    private final NotificationWebSocketHandler webSocketHandler;

    @Async("notificationExecutor")
    public void pushUnread(Long userId, String content) {
        try {
            webSocketHandler.pushToUser(userId, content, countUnread(userId));
        } catch (Exception e) {
            log.warn("WebSocket 推送失败（不影响主流程）: {}", e.getMessage());
        }
    }

    public long countUnread(Long userId) {
        return notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getIsRead, 0));
    }

    public PageResult<NotificationVO> page(Long userId, PageQuery query, Boolean onlyUnread) {
        LambdaQueryWrapper<Notification> wrapper = new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(onlyUnread != null && onlyUnread, Notification::getIsRead, 0)
                .orderByDesc(Notification::getCreateTime);
        Page<Notification> page = notificationMapper.selectPage(PageUtils.toPage(query), wrapper);
        List<NotificationVO> list = page.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(list, page.getTotal(), page.getCurrent(), page.getSize());
    }

    public void markRead(Long userId, Long id) {
        Notification notification = notificationMapper.selectById(id);
        if (notification == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "通知不存在");
        }
        if (!notification.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权操作该通知");
        }
        if (notification.getIsRead() == 0) {
            notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
                    .eq(Notification::getId, id)
                    .set(Notification::getIsRead, 1));
        }
    }

    public void markAllRead(Long userId) {
        notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getIsRead, 0)
                .set(Notification::getIsRead, 1));
    }

    private NotificationVO toVO(Notification notification) {
        return NotificationVO.builder()
                .id(notification.getId())
                .content(notification.getContent())
                .kind(notification.getKind())
                .isRead(notification.getIsRead())
                .createTime(notification.getCreateTime())
                .build();
    }
}
