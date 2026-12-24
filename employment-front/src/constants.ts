/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import type { RoleKey } from '@/types/api'

/**
 * 全局常量：跨批次复用的映射表集中在此
 * 🎤 答辩可讲：映射表优于 if-else 散落——新增角色/状态只加一行，
 *    守卫、登录页、布局、标签组件自动跟随。
 */

/** 各角色登录后的落地页（守卫与登录页共用，避免两处硬编码） */
export const HOME_BY_ROLE: Record<RoleKey, string> = {
  STUDENT: '/student/dashboard',
  COMPANY: '/enterprise/dashboard',
  ADMIN: '/admin/dashboard',
  TEACHER: '/teacher/dashboard',
}

export const MOBILE_HOME_BY_ROLE: Record<RoleKey, string> = {
  STUDENT: '/m/workbench',
  COMPANY: '/m/enterprise/dashboard',
  ADMIN: '/m/admin/dashboard',
  TEACHER: '/m/teacher/dashboard',
}

/** 系统名称（标题 / 页头 / 页脚统一取用） */
export const APP_NAME = '校园直聘'

/** 角色中文名（三端页头与用户管理共用） */
export const ROLE_LABEL: Record<RoleKey, string> = {
  STUDENT: '学生',
  COMPANY: '企业',
  ADMIN: '管理员',
  TEACHER: '指导老师',
}

/**
 * 演示账号（登录页一键填充，答辩演示提速）
 *
 * ⚠️ 实测纠正：开发文档与 API文档 §13.5 都写"管理员 admin/admin123"，
 *    但 data.sql 里 admin 的 BCrypt 密文与 student1、company1 **完全相同**
 *    （同一串 $2a$10$JqQUYNyV...），实测 admin/admin123 返回 401，
 *    admin/123456 才能登录。以数据库为准，避免答辩现场第一个动作就翻车。
 */
export const DEMO_ACCOUNTS: { label: string; role: RoleKey; username: string; password: string }[] =
  import.meta.env.DEV || import.meta.env.MODE === 'demo' ? [
  { label: '管理员', role: 'ADMIN', username: 'admin', password: '123456' },
  { label: '学生', role: 'STUDENT', username: 'student1', password: '123456' },
  { label: '企业', role: 'COMPANY', username: 'company1', password: '123456' },
] : []

/**
 * 🎤 状态 → 标签主题「单表驱动双端」：
 * PC(el-tag) 与 H5(van-tag) 共用一张映射（批次六接入），
 * 新增状态只加一行，两端自动同步。
 *
 * ⚠️ 这里用内联字面量类型而非 import，是为了避免 constants → components
 *    的反向依赖（StatusTag.vue / StatusTagM.vue 都消费本表）。
 */
export const STATUS_THEME: Record<
  string,
  {
    ep: 'primary' | 'success' | 'warning' | 'info' | 'danger'
    vant: 'primary' | 'success' | 'warning' | 'danger' | 'default'
    /** el-tag 用 dark / van-tag 用 plain=false（实心），用于强调终态 */
    solid?: boolean
    /** 未知状态兜底文案（后端返回了枚举外的值时显示） */
    label?: string
  }
> = {
  // —— 投递主状态（ApplicationStatus）——
  SUBMITTED: { ep: 'info', vant: 'default', label: '已投递' },
  VIEWED: { ep: 'info', vant: 'default', label: '已查看' },
  INTERVIEWING: { ep: 'primary', vant: 'primary', label: '面试中' },
  OFFER_PENDING: { ep: 'warning', vant: 'warning', label: '待确认 Offer' },
  HIRED: { ep: 'success', vant: 'success', solid: true, label: '已录用' },
  REJECTED: { ep: 'danger', vant: 'danger', label: '已拒绝' },
  WITHDRAWN: { ep: 'info', vant: 'default', label: '已撤回' },
  EXPIRED: { ep: 'info', vant: 'default', label: '已失效' },
  // —— 面试轮次状态（InterviewStatus）——
  PENDING_CONFIRM: { ep: 'warning', vant: 'warning', label: '等待学生确认' },
  CONFIRMED: { ep: 'primary', vant: 'primary', label: '已确认' },
  PASSED: { ep: 'success', vant: 'success', label: '已通过' },
  FAILED: { ep: 'danger', vant: 'danger', label: '未通过' },
  // —— 审核状态（AuditStatus）——
  PENDING: { ep: 'warning', vant: 'warning', label: '审核中' },
  APPROVED: { ep: 'success', vant: 'success', label: '已通过' },
  CLOSED: { ep: 'info', vant: 'default', label: '已停止招聘' },
}

/** 投递状态筛选项（页面下拉与筛选按钮共用，顺序即展示顺序） */
export const APPLICATION_STATUS_OPTIONS: { value: string; label: string }[] = [
  'SUBMITTED',
  'VIEWED',
  'INTERVIEWING',
  'OFFER_PENDING',
  'HIRED',
  'REJECTED',
  'WITHDRAWN',
  'EXPIRED',
].map((value) => ({ value, label: STATUS_THEME[value]?.label ?? value }))

/** 本地存储键名（request.ts 与 stores 共用，避免字符串散落） */
export const STORAGE_KEYS = {
  ACCESS: 'accessToken',
  REFRESH: 'refreshToken',
  USER: 'user',
} as const
