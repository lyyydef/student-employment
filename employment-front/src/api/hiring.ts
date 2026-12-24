/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { http } from '@/utils/request'
import type { ResumeVersion } from './resume'
import type { PageResult } from '@/types/api'

export interface Conversation {
  id: number
  jobId: number
  title: string
  contact: string
  lastMessage: string | null
  updatedAt: string
  unread: number
}
export interface ChatMessage {
  id: number
  mine: boolean
  content: string
  sharedJobId?: number
  resume: boolean
  sentAt: string
  read: boolean
}
export interface Draft {
  clientId: string
  content?: string
  resumeId?: number
  sharedJobId?: number
}
export interface Talent {
  studentId: number
  applicationId: number
  name: string
  major: string
  jobTitle: string
  tags: string
  note: string
  updatedAt: string
}
export interface ScheduleItem {
  kind: 'EVENT' | 'INTERVIEW' | 'OFFER'
  targetId: number
  title: string
  time: string
  location?: string
  pending: boolean
  interviewId?: number
}

export const chatApi = {
  start: (data: { jobId?: number; applicationId?: number }) => http.post<number>('/chat/threads', data),
  threads: (selected?: number) => http.get<Conversation[]>('/chat/threads', { selected }),
  unread: () => http.get<number>('/chat/unread', undefined, { silent: true }),
  messages: (id: number, before?: number) =>
    http.get<ChatMessage[]>(`/chat/threads/${id}/messages`, { before }),
  send: (id: number, draft: Draft) => http.post<null>(`/chat/threads/${id}/messages`, draft),
  read: (id: number, through: number) => http.put<null>(`/chat/threads/${id}/read?through=${through}`),
  resume: (messageId: number) => http.get<ResumeVersion>(`/chat/messages/${messageId}/resume`),
}
export const talentApi = {
  snapshot: (id: number) => http.get<{version: ResumeVersion | null}>(`/applications/${id}/resume-snapshot`),
  add: (id: number) => http.post<null>(`/company/talent/applications/${id}`),
  list: (pageNum: number, pageSize: number, keyword: string) =>
    http.get<PageResult<Talent>>('/company/talent', { pageNum, pageSize, keyword }),
  edit: (id: number, tags: string, note: string) => http.put<null>(`/company/talent/${id}`, { tags, note }),
  remove: (id: number) => http.delete<null>(`/company/talent/${id}`),
}
export const scheduleApi = {
  month: (year: number, month: number) => http.get<ScheduleItem[]>('/students/me/calendar', { year, month }),
}
