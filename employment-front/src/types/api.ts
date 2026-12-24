/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 后端契约类型（对照《API文档.md》与后端真实代码逐字段核验）
 *
 * ⚠️ 本文件是**全局契约的单一来源**：只放跨模块复用的通用结构；
 *    各业务模块的 VO 放在自己的 api/*.ts 里（job.ts / resume.ts …），
 *    与开发文档的组织方式保持一致。
 */

/** 统一响应体（文档 §1.1；实现见 common/result/Result.java） */
export interface ApiResponse<T = unknown> {
  code: number
  message: string
  data: T
}

/**
 * 分页请求参数
 * ⚠️ 注意字段名是 pageNum（不是常见库的 page），pageSize 上限 100
 *    ——见 common/result/PageQuery.java 的 @Max(100)
 */
export interface PageQuery {
  pageNum?: number
  pageSize?: number
  keyword?: string
  sortField?: string
  sortOrder?: 'asc' | 'desc'
}

/** 分页响应结构（common/result/PageResult.java） */
export interface PageResult<T> {
  list: T[]
  total: number
  pageNum: number
  pageSize: number
}

/**
 * 角色枚举
 * 后端枚举常量名：STUDENT / COMPANY / ADMIN / TEACHER（common/enums/RoleKey.java）
 * ⚠️ 开发文档里出现过 'enterprise' 的写法，与后端不符，统一用 COMPANY。
 */
export type RoleKey = 'STUDENT' | 'COMPANY' | 'ADMIN' | 'TEACHER'

/**
 * 用户视图对象
 *
 * ⚠️ 实测差异（已按后端真实行为收敛，勿照抄 API文档 §2.1 的示例）：
 *  - `/auth/login`、`/auth/register`、`/auth/refresh`、`/auth/me`
 *    → 走 AuthService.currentUser()，下列字段**全部有值**；
 *  - `/admin/users`（AdminService.pageUsers）
 *    → 只填 id / username / roleKey / status，
 *      realName、major、companyName 等恒为 null。列表页不要依赖它们。
 */
export interface UserVO {
  id: number
  username: string
  roleKey: RoleKey
  /** 1 正常 / 0 封禁 */
  status: 0 | 1
  studentId?: number | null
  realName?: string | null
  major?: string | null
  graduationYear?: number | null
  education?: string | null
  companyId?: number | null
  companyName?: string | null
  /** PENDING / APPROVED / REJECTED */
  companyAuditStatus?: string | null
  companyRejectReason?: string | null
}

/** 登录响应（common/vo/LoginVO.java）——注册与刷新返回同一结构 */
export interface LoginVO {
  tokenType: string
  accessToken: string
  refreshToken: string
  /** access token 有效期（秒），后端为 7200 */
  expiresIn: number
  user: UserVO
}

/* ─────────────── 业务状态枚举（与后端 enum 的 name() 严格一致）─────────────── */

/** 投递主状态（common/enums/ApplicationStatus.java） */
export type ApplicationStatus =
  | 'SUBMITTED'
  | 'VIEWED'
  | 'INTERVIEWING'
  | 'OFFER_PENDING'
  | 'HIRED'
  | 'REJECTED'
  | 'WITHDRAWN'
  | 'EXPIRED'

/** 投递拒绝/失效原因（common/enums/RejectReason.java） */
export type RejectReason =
  | 'STUDENT_WITHDRAWN'
  | 'STUDENT_REJECTED'
  | 'COMPANY_ELIMINATED'
  | 'COMPANY_SCREENING_REJECTED'
  | 'INTERVIEW_CONFIRM_TIMEOUT'
  | 'COMPANY_FEEDBACK_TIMEOUT'
  | 'OFFER_CONFIRM_TIMEOUT'
  | 'NOT_VIEWED_TIMEOUT'
  | 'VIEWED_NO_INVITE_TIMEOUT'

/** 面试轮次状态（common/enums/InterviewStatus.java） */
export type InterviewStatus =
  | 'PENDING_CONFIRM'
  | 'CONFIRMED'
  | 'PASSED'
  | 'FAILED'
  | 'EXPIRED'

/** 审核状态（common/enums/AuditStatus.java）——企业与职位共用 */
export type AuditStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'CLOSED'

/** 企业审核状态别名（语义化，便于阅读） */
export type CompanyAuditStatus = AuditStatus

/* ─────────────── 后端统一错误码（common/constant/ResultCode.java）─────────────── */

export const ResultCode = {
  SUCCESS: 200,
  BAD_REQUEST: 400,
  UNAUTHORIZED: 401,
  FORBIDDEN: 403,
  NOT_FOUND: 404,
  METHOD_NOT_ALLOWED: 405,
  CONFLICT: 409,
  TOO_MANY_REQUESTS: 429,
  INTERNAL_ERROR: 500,
  /** 每日投递限额已满 */
  DAILY_LIMIT_EXCEEDED: 1001,
  /** 冷却期内不可重复投递 */
  COOLDOWN_NOT_EXPIRED: 1002,
  /** 面试邀约已超时 */
  INTERVIEW_TIMEOUT: 1003,
  /** 当前状态不允许该操作 */
  ILLEGAL_STATE: 1004,
  OFFER_TIMEOUT: 1005,
} as const
