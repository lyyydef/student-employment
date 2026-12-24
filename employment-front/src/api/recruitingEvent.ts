/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { http } from '@/utils/request'
import type { PageResult } from '@/types/api'

export const eventKinds = { TALK: '企业宣讲', ONLINE: '线上交流', FAIR: '双选会' } as const
export type EventKind = keyof typeof eventKinds
export const eventStatuses = { PENDING: '待审核', APPROVED: '已公开', REJECTED: '已驳回' } as const

export interface EventDraft {
  title: string
  kind: EventKind
  startsAt: string
  location: string
  description: string
  jobId: number | null
}

export interface RecruitingEvent extends EventDraft {
  id: number
  companyName: string
  jobTitle: string | null
  status: keyof typeof eventStatuses
  rejectReason: string | null
}

export interface Attendee {
  studentId: number
  name: string | null
  major: string | null
  registeredAt: string
  checkedInAt: string | null
}

export type CalendarEvent = Pick<RecruitingEvent, 'id' | 'title' | 'kind' | 'startsAt'>

export interface EventParticipation {
  registered: boolean
  canCheckIn: boolean
  checkedInAt: string | null
  opensAt: string | null
  closesAt: string | null
}

const catalogue = '/recruiting-events'
const student = '/student/recruiting-events'
const company = '/company/recruiting-events'
const admin = '/admin/recruiting-events'

export const calendarPath = (mobile: boolean) => mobile ? '/m/events' : '/events'
export const myEventsPath = (mobile: boolean) => mobile ? '/m/my-events' : '/student/events'
export const eventStarted = (event: RecruitingEvent) => Date.parse(event.startsAt + '+08:00') <= Date.now()

export const recruitingEventsApi = {
  upcoming: (pageNum = 1, pageSize = 12) =>
    http.get<PageResult<RecruitingEvent>>(catalogue, { pageNum, pageSize }, { silent: true }),
  month: (year: number, month: number, signal: AbortSignal) =>
    http.get<CalendarEvent[]>(catalogue + '/calendar', { year, month }, { signal, silent: true }),
  detail: (id: string, signal: AbortSignal) =>
    http.get<RecruitingEvent>(`${catalogue}/${id}`, undefined, { signal, silent: true }),
  mine: () => http.get<RecruitingEvent[]>(student, undefined, { silent: true }),
  participation: (id: string, signal: AbortSignal) =>
    http.get<EventParticipation>(`${student}/${id}/participation`, undefined, { signal, silent: true }),
  checkIn: (id: number) => http.put<EventParticipation>(`${student}/${id}/check-in`),
  register: (id: number) => http.put<void>(`${student}/${id}/registration`),
  cancel: (id: number) => http.delete<void>(`${student}/${id}/registration`),
  companyEvents: () => http.get<RecruitingEvent[]>(company),
  submit: (event: EventDraft) => http.post<void>(company, event),
  resubmit: (id: number, event: EventDraft) => http.put<void>(`${company}/${id}`, event),
  roster: (id: number) => http.get<Attendee[]>(`${company}/${id}/attendees`),
  reviewQueue: () => http.get<RecruitingEvent[]>(admin),
  review: (id: number, approved: boolean, reason: string, silent = false) =>
    http.put<void>(`${admin}/${id}/review`, { approved, reason }, { silent }),
}
