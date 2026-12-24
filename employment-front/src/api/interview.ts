/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { http } from '@/utils/request'
import type { InterviewStatus, PageResult } from '@/types/api'

/** 面试轮次视图对象（common/vo/InterviewVO.java） */
export interface InterviewVO {
  id: number
  applicationId: number
  /** 1 初试 / 2 复试 / 3 终面 */
  round: number
  roundName: string
  status: InterviewStatus
  /** 后端 InterviewStatus.getDesc()：待确认邀约 / 已确认 / 通过 / 淘汰 / 已超时 */
  statusDesc: string
  interviewTime: string | null
  availableTimes?: string[]
  location: string | null
  inviteTime: string | null
  confirmTime: string | null
  feedbackTime: string | null
  rejectionNote?: string | null
  evaluation?: string | null
}

export interface RescheduleRequestVO {
  id: number
  interviewId: number
  originalTime: string
  proposedTime: string
  reason: string
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'EXPIRED'
  createdAt: string
  decidedAt: string | null
  decisionNote: string | null
}

/** 面试轮次上限（InterviewService.MAX_ROUND） */
export const MAX_INTERVIEW_ROUND = 3

/** 邀约确认时限（天）——TimeoutScanTask.INTERVIEW_CONFIRM_TIMEOUT_DAYS = 3 */
export const INTERVIEW_CONFIRM_DAYS = 3

/** 企业反馈时限（天）——约面试时间起算，TimeoutScanTask.INTERVIEW_FEEDBACK_TIMEOUT_DAYS = 7 */
export const INTERVIEW_FEEDBACK_DAYS = 7

/** 初试 / 复试 / 终面（后端 InterviewStatus.roundName 的同一张表） */
export const ROUND_NAMES = ['初试', '复试', '终面'] as const
export const INTERVIEW_ROUND_FOCUS = [
  { title: '基础沟通', detail: '了解岗位意向、基本条件和到岗时间', evaluation: '记录岗位意向、到岗时间及复试待核实的问题' },
  { title: '岗位实务', detail: '通过项目经历与场景题验证岗位能力', evaluation: '记录关键技能、案例证据和需要重点复核的表现' },
  { title: '录用评估', detail: '确认协作方式、工作预期和录用条件', evaluation: '记录团队协作、到岗安排和录用判断' },
] as const
export const roundFocus = (round: number) => INTERVIEW_ROUND_FOCUS[round - 1]

/** 某轮是否为终面（终面 PASS 会直接把投递推进到 OFFER_PENDING） */
export const isFinalRound = (round: number) => round >= MAX_INTERVIEW_ROUND

export const interviewsApi = {
  /**
   * 某投递的全部面试轮次（API文档 §5.4）
   * 权限：学生本人 / 职位所属企业 / 管理员
   */
  records: (applicationId: number) =>
    http.get<InterviewVO[]>(`/interviews/records/${applicationId}`),

  /**
   * 学生确认邀约：PENDING_CONFIRM → CONFIRMED（幂等）
   * ⚠️ 超时返回 1003；但后端**没有**实现"学生拒绝邀约"接口，
   *    因此界面上只提供"确认参加"，不画"拒绝"按钮（不画不存在的功能）。
   */
  confirm: (id: number, selectedTime?: string) =>
    http.put<InterviewVO>(`/interviews/${id}/confirm`, selectedTime ? { selectedTime } : undefined),

  rescheduleHistory: (id: number, pageNum = 1, pageSize = 5) =>
    http.get<PageResult<RescheduleRequestVO>>(`/interviews/${id}/reschedule-requests`, { pageNum, pageSize }),

  requestReschedule: (id: number, proposedTime: string, reason: string) =>
    http.post<RescheduleRequestVO>(`/interviews/${id}/reschedule-requests`, { proposedTime, reason }),

  decideReschedule: (id: number, approved: boolean, note: string) =>
    http.put<RescheduleRequestVO>(`/interview-reschedule-requests/${id}/decision`, { approved, note }),

  /* ─────────── 企业侧动作 ─────────── */

  /**
   * 企业发起面试邀约（API文档 §5.1）
   *
   * ⚠️ 前置条件（InterviewService.invite）：
   *   投递状态必须是 **VIEWED** 或 INTERVIEWING；
   *   且上一轮不能还处于 PENDING_CONFIRM / CONFIRMED（"当前轮次尚未结束"）。
   *   因此候选人页的"邀请面试"按钮只在 VIEWED 时可用——把后端守卫条件画出来。
   * 时间格式必须是 `yyyy-MM-dd HH:mm:ss`（后端 @JsonFormat 指定）。
   */
  invite: (applicationId: number, data: { interviewTime: string; location?: string; alternativeTimes?: string[] }) =>
    http.post<InterviewVO>(`/interviews/${applicationId}/invite`, data),

  /**
   * 企业反馈面试结果（API文档 §5.3）
   *
   * ⚠️ 前置条件：该轮必须已是 **CONFIRMED**（"学生尚未确认邀约，不能反馈面试结果"）。
   *
   * 结果流转：
   *   PASS + 非终面 → 当前轮 PASSED，并**自动创建下一轮** PENDING_CONFIRM
   *                   （下一轮时间/地点在本次反馈里一并提交）
   *   PASS + 终面   → 当前轮 PASSED，投递 → OFFER_PENDING（Offer 无需企业再点发放）
   *   FAIL          → 当前轮 FAILED，投递 → REJECTED（reason=COMPANY_ELIMINATED）
   */
  feedback: (
    id: number,
    data: { result: 'PASS' | 'FAIL'; nextInterviewTime?: string; nextLocation?: string; rejectionNote?: string; evaluation?: string; alternativeTimes?: string[]; offer?: { pay: string; workplace: string; startsOn: string; probation: string; instructions: string } },
  ) => http.put<InterviewVO>(`/interviews/${id}/feedback`, data),
}
