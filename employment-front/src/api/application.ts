/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { http } from '@/utils/request'
import type { ApplicationStatus, PageQuery, PageResult, RejectReason } from '@/types/api'

/** 学生视角的投递记录（common/vo/ApplicationVO.java） */
export interface ApplicationVO {
  id: number
  jobId: number
  jobTitle: string | null
  salary: string | null
  companyName: string | null
  status: ApplicationStatus
  /** 后端 ApplicationStatus.getDesc() 的中文描述，直接展示即可 */
  statusDesc: string
  rejectReason: RejectReason | null
  rejectReasonDesc: string | null
  resumeId: number
  createTime: string
  updateTime: string
}

/**
 * 企业视角的投递（common/vo/CompanyApplicationVO.java）
 * 比学生视角多出学生的结构化简历预览与 PDF 附件。
 */
export interface CandidateVO {
  id: number
  snapshotAvailable: boolean
  resumeVersion: number | null
  jobId: number
  jobTitle: string | null
  status: ApplicationStatus
  statusDesc: string
  studentId: number
  studentName: string | null
  major: string | null
  graduationYear: number | null
  education: string | null
  /** JSON 数组字符串，字段名由学生自行填写，前端按兼容键读取 */
  educationJson: string | null
  projectJson: string | null
  skillJson: string | null
  summary?: string | null
  intention?: string | null
  phone?: string | null
  email?: string | null
  city?: string | null
  github?: string | null
  internshipJson?: string | null
  campusJson?: string | null
  attachments?: AttachmentVO[]
  attachment: AttachmentVO | null
  createTime: string
  updateTime: string
}

/** 简历附件（common/vo/AttachmentVO.java） */
export interface AttachmentVO {
  id: number
  resumeId: number
  fileName: string
  /** 形如 /api/v1/files/1/download，需带 Authorization 头访问 */
  downloadUrl: string
  fileSize: number | null
  uploadTime: string
}

/** 投递接口返回的是裸 Application 实体（不是 VO） */
export interface ApplicationEntity {
  id: number
  jobId: number
  studentId: number
  resumeId: number
  status: ApplicationStatus
  rejectReason: RejectReason | null
  version: number
  createTime: string
  updateTime: string
}

/**
 * 投递洞察（ApplicationInsightVO.java）。
 * 样本不足时 dataSufficient=false，统计块应隐藏，只展示 insufficientHint。
 * timingInsight 是平台对照，不是本人数据，展示时必须标明。
 */
export interface ApplicationInsight {
  sampleSize: number
  dataSufficient: boolean
  insufficientHint: string | null
  viewLatency: {
    samples: number
    avgHours: number | null
    medianHours: number | null
    fastestHours: number | null
    slowestHours: number | null
  } | null
  timingInsight: {
    platformWide: boolean
    platformSamples: number
    buckets: { label: string; applied: number; viewed: number; viewRate: number | null }[]
    bestBucket: string | null
    conclusion: string | null
  } | null
  funnel: {
    applied: number
    viewed: number
    interviewed: number
    hired: number
    inProgress: number
  } | null
  interviewRounds: {
    round: number
    roundName: string
    reached: number
    advanced: number
    passRate: number | null
  }[]
  rejectReasons: { reason: string; reasonDesc: string; count: number }[]
  quotaToday: { used: number; limit: number; remaining: number } | null
}

export interface MajorInsight {
  major: string | null
  peerCount: number
  sampleSize: number
  dataSufficient: boolean
  hint: string | null
  topCompanies: { name: string; count: number }[]
  topOfferJobs: { name: string; count: number }[]
}

export interface ResumeEffect {
  resumeCount: number
  comparable: boolean
  hint: string | null
  viewRateDelta: number | null
  resumes: {
    resumeId: number
    title: string
    applied: number
    viewed: number
    viewRate: number | null
    enough: boolean
  }[]
}

export const applicationsApi = {
  /**
   * 学生投递（API文档 §4.1）
   * 业务约束：每日 10 个（1001）/ 撤回后 7 天冷却（1002）/
   * 同职位活跃投递去重（1004）/ 职位未过审或没有简历（400）
   */
  apply: (jobId: number, resumeId?: number) =>
    http.post<ApplicationEntity>('/applications', { jobId, resumeId }),

  /** 学生查看我的投递，可按 status 过滤 */
  list: (params?: PageQuery & { status?: ApplicationStatus }) =>
    http.get<PageResult<ApplicationVO>>('/applications', params),

  /** 投递策略教练：本人漏斗 / 查看时效 / 轮次通过率 + 平台时机对照 */
  insight: () => http.get<ApplicationInsight>('/student/application-insight'),

  /** 同专业就业情报：不含本人，样本不足只返回说明 */
  majorInsight: () => http.get<MajorInsight>('/student/major-insight'),

  /** 简历效果：按已有投递比较各份简历的已读率，样本不足不给提升结论 */
  resumeEffect: () => http.get<ResumeEffect>('/student/resume-effect'),

  /** 投递详情：学生本人 / 职位所属企业 / 管理员 */
  detail: (id: number) => http.get<ApplicationVO>(`/applications/${id}`),

  /** 学生撤回：仅 SUBMITTED / VIEWED 可撤回，否则 1004 */
  withdraw: (id: number, silent = false) =>
    http.put<ApplicationEntity>(`/applications/${id}/withdraw`, undefined, { silent }),

  rejectScreening: (id: number, reason: string, silent = false) =>
    http.put<ApplicationEntity>(`/applications/${id}/reject`, { reason }, { silent }),

  /**
   * 学生确认/拒绝 Offer（API文档 §4.6）
   * accept=true → HIRED；false → REJECTED（rejectReason=STUDENT_REJECTED）
   */
  confirmOffer: (id: number, accept: boolean) =>
    http.put<ApplicationEntity>(`/applications/${id}/offer/confirm`, { accept }),

  /** 企业：收到的投递（含学生结构化简历 + 附件），可按职位/状态过滤 */
  companyList: (params?: PageQuery & { jobId?: number; status?: ApplicationStatus; completedInterviews?: boolean }) =>
    http.get<PageResult<CandidateVO>>('/company/applications', params),

  /** 🎤 企业查看简历：SUBMITTED → VIEWED（幂等），同时触发对学生的 WS 通知 */
  markViewed: (id: number) => http.put<ApplicationEntity>(`/applications/${id}/view`),
}
