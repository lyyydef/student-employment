/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { http } from '@/utils/request'
import type { JobVO } from './job'
import type { PageResult } from '@/types/api'

export interface Preference {
  positionName?: string
  city?: string
  industry?: string
  jobType?: string
  minSalary?: number
  availableFrom?: string
}

export interface MarkedJob {
  jobId: number
  title: string
  companyName: string
  job: JobVO | null
  markedAt: string
  saved: boolean
}

const base = '/students/me'
export const careerApi = {
  preference: () => http.get<Preference>(base + '/preference'),
  save: (data: Preference) => http.put<null>(base + '/preference', data),
  list: (type: 'FAVORITES' | 'HISTORY', pageNum: number, pageSize: number) =>
    http.get<PageResult<MarkedJob>>(base + '/job-marks', { type, pageNum, pageSize }),
  visit: (id: number) => http.put<boolean>(base + '/history/' + id),
  favorite: (id: number) => http.put<null>(base + '/favorites/' + id),
  unfavorite: (id: number) => http.delete<null>(base + '/favorites/' + id),
  forget: (id: number) => http.delete<null>(base + '/history/' + id),
  clearHistory: () => http.delete<null>(base + '/history'),
}
