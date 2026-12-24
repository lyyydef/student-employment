/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { http } from '@/utils/request'
import type { AuditStatus, PageQuery, PageResult } from '@/types/api'

export type JobTagType = 'ROLE' | 'SKILL' | 'MAJOR'

export interface JobTag {
  type: JobTagType
  label: string
  value: string
}

export type JobSuggestion = JobTag | { type: 'JOB'; label: string; jobId: number }

export interface JobSearchParams extends PageQuery {
  tag?: string
  major?: string
  city?: string
  jobType?: string
  industry?: string
  minSalary?: number
  companyId?: number
}

export const jobTypes = ['实习', '全职', '兼职']
export interface JobConditions {
  city?: string
  address?: string
  jobType?: string
  education?: string
  graduationYear?: number
  headcount?: number
  daysPerWeek?: number
  internMonths?: number
  deadline?: string
  benefits?: string
}

/** 职位视图对象（common/vo/JobVO.java） */
export interface JobVO {
  id: number
  companyId: number
  companyName: string | null
  companyPublished?: boolean
  recruiting?: boolean
  conditions?: JobConditions
  remainingSlots?: number | null
  title: string
  description: string
  requirement: string
  salary: string | null
  major: string | null
  tags?: JobTag[]
  auditStatus: AuditStatus
  rejectReason: string | null
  /** ISO 字符串，实测形如 2026-09-21T12:08:16 */
  createTime: string
  updateTime: string
}

/** 发布/修改职位的请求体（common/dto/JobRequest.java） */
export interface JobRequest {
  conditions?: JobConditions
  title: string
  description: string
  requirement: string
  salary?: string
  major?: string
}

/**
 * 🎤 智能匹配结果项（JobController.match 手工拼的 LinkedHashMap，非 VO）
 * ⚠️ rating 的真实取值来自 MatchResult.getRating()：
 *    高度推荐 / 推荐 / 可以考虑 / 匹配度较低
 *    ——API文档 §3.6 示例里的"高度匹配/部分匹配"是错的。
 * 计分口径：专业 40 分（完全包含得满分）+ 技能每命中 15 分、上限 60 分。
 */
export interface MatchItem {
  jobId: number
  jobTitle: string
  companyName: string | null
  salary: string | null
  /** 0~100 */
  matchScore: number
  rating: string
  /** "40/40" */
  majorDetail: string
  /** "45/60" */
  skillDetail: string
}

export const jobsApi = {
  list: (params?: JobSearchParams, signal?: AbortSignal) =>
    http.get<PageResult<JobVO>>('/jobs', params, { signal }),

  suggestions: (keyword: string, signal: AbortSignal) =>
    http.get<JobSuggestion[]>('/jobs/suggestions', { keyword }, { signal, silent: true }),

  /** 详情：游客可看（已审核）；企业本人可看自己的任意状态；管理员可看全部 */
  detail: (id: number | string) => http.get<JobVO>(`/jobs/${id}`),

  /** 🎤 智能匹配（角色 STUDENT）：算法在后端（策略模式），前端只做结果可视化 */
  match: () => http.get<MatchItem[]>('/jobs/match'),

  /** 企业侧：我的职位（全部审核状态，可按 auditStatus 过滤） */
  myJobs: (params?: PageQuery & { auditStatus?: string }) =>
    http.get<PageResult<JobVO>>('/company/jobs', params),

  /** 企业发布职位：需资质审核通过；发布后进入 PENDING */
  create: (data: JobRequest) => http.post<JobVO>('/jobs', data),

  /** 企业修改职位：修改后重新进入 PENDING（已通过审核的职位会下架重审） */
  update: (id: number, data: JobRequest) => http.put<JobVO>(`/jobs/${id}`, data),

  /** 停止招聘：仅 APPROVED 可停，停后学生端不可见、不可新投递 */
  close: (id: number, silent = false) => http.put<JobVO>(`/jobs/${id}/close`, undefined, { silent }),

  /** 重新开放：CLOSED → PENDING，通过审核后才重新公开 */
  reopen: (id: number, silent = false) => http.put<JobVO>(`/jobs/${id}/reopen`, undefined, { silent }),
}
