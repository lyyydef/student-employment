/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { http } from '@/utils/request'
import type { PageQuery, PageResult } from '@/types/api'

/** 通知视图对象（common/vo/NotificationVO.java） */
export interface NotificationVO {
  id: number
  content: string
  kind?: 'ADMIN_MESSAGE' | 'PASSWORD_RESET' | null
  /** 0 未读 / 1 已读（后端是 TINYINT，不是 boolean） */
  isRead: 0 | 1
  createTime: string
}

export const notificationsApi = {
  /** 我的通知列表（API文档 §8.1），onlyUnread=true 只看未读 */
  list: (params?: PageQuery & { onlyUnread?: boolean }) =>
    http.get<PageResult<NotificationVO>>('/notifications', params),

  /**
   * 🎤 红点唯一可信来源（API文档 §8.2）
   *
   * WS 推送帧里其实带了真实未读数（后端 NotificationService.pushUnread 会算），
   * 但通信协议上不保证——所以策略是：**只把 WS 当"敲门"，收到就回拉本接口校准**。
   * 这样即使将来后端把推送里的 unreadCount 固定为 0，前端也无需改动。
   * silent：红点是非关键路径，失败不弹提示。
   */
  unreadCount: () => http.get<{ unreadCount: number }>('/notifications/unread-count', undefined, { silent: true }),

  /** 标记单条已读（幂等） */
  markRead: (id: number, silent = false) =>
    http.put<null>(`/notifications/${id}/read`, undefined, { silent }),

  /** 全部标记已读 */
  readAll: () => http.put<null>('/notifications/read-all'),
}

/**
 * 通知表没有关联记录字段，只能按现有文案判断该去哪。
 * 学生通知都落在「我的投递」；职位审核是企业自己的职位列表。
 */
export function notificationTarget(n: NotificationVO, mobile = false, role = 'STUDENT'): string | null {
  if (n.kind) return null
  const { content } = n
  if (role === 'TEACHER' && /就业证明/.test(content)) return mobile ? '/m/teacher/dashboard' : '/teacher/dashboard'
  if (role === 'STUDENT' && /就业证明|延期申请|确认入职|收到录用 Offer/.test(content)) return mobile ? '/m/offers' : '/student/offers'
  if (role === 'COMPANY' && /Offer 延期申请/.test(content)) return mobile ? '/m/enterprise/onboarding' : '/enterprise/onboarding'
  if (/职位《.+》已通过审核|职位《.+》被驳回|职位《.+》已被管理员下线/.test(content)) {
    return mobile ? null : '/enterprise/jobs'
  }
  if (/企业资质/.test(content)) return mobile ? null : '/enterprise/dashboard'
  if (/重新提交了资质审核/.test(content)) return mobile ? null : '/admin/companies'
  if (/账号已解封|账号已被管理员封禁/.test(content)) return null
  if (/投递|面试|Offer|录用/.test(content)) {
    if (role === 'COMPANY') return mobile ? '/m/enterprise/candidates' : '/enterprise/candidates'
    if (role === 'STUDENT') return mobile ? '/m/profile' : '/student/applications'
  }
  return null
}
