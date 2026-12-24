/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { http } from '@/utils/request'
import type { PageQuery, PageResult } from '@/types/api'

/** 公告视图对象（common/vo/AnnouncementVO.java） */
export interface AnnouncementVO {
  id: number
  title: string
  content: string
  publishTime: string
}

export const announcementsApi = {
  /** 公告列表（公开，API文档 §10.1） */
  list: (params?: PageQuery) => http.get<PageResult<AnnouncementVO>>('/announcements', params),

  /** 公告详情（公开，API文档 §10.2） */
  detail: (id: number | string) => http.get<AnnouncementVO>(`/announcements/${id}`),
}
