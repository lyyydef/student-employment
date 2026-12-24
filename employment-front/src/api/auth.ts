/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { http } from '@/utils/request'
import { STORAGE_KEYS } from '@/constants'
import type { LoginVO, UserVO } from '@/types/api'

/** 注册请求体（common/dto/RegisterRequest.java 的真实字段） */
export interface RegisterPayload {
  username: string
  password: string
  roleKey: 'STUDENT' | 'COMPANY'
  /** 学生注册可选：真实姓名 / 专业 / 毕业年份 / 学历 */
  realName?: string
  major?: string
  graduationYear?: number
  education?: string
  /**
   * 企业注册**必填**：AuthService.register 里
   * `if (request.getCompanyName() == null || isBlank) throw 企业注册必须填写企业名称`
   * ——API文档 §2.2 没写这条，前端注册表单必须收集它，否则企业注册必然 400。
   */
  companyName?: string
}

export interface PhoneBinding {
  maskedPhone: string | null
  smsAvailable: boolean
  smsVerified: boolean
}

export interface SmsDelivery {
  channel: 'inbox' | 'mock' | 'tencent'
  previewCode?: string
}

/**
 * 认证模块（API文档 §2）
 * - 注册后端直接返回完整 LoginVO（自动登录语义，无需再调登录接口）
 * - 登录失败 = HTTP 401 + data.code 401（AuthService 抛 UNAUTHORIZED）
 */
export const authApi = {
  loginOptions: (signal: AbortSignal) =>
    http.get<{ smsAvailable: boolean }>('/auth/login/options', undefined, { silent: true, signal }),
  login: (data: { account: string; password: string }) => http.post<LoginVO>('/auth/login/password', data),
  sendLoginCode: (phone: string) => http.post<SmsDelivery | null>('/auth/login/sms/code', { phone }),
  loginBySms: (phone: string, code: string) => http.post<LoginVO>('/auth/login/sms', { phone, code }),

  phoneBinding: () => http.get<PhoneBinding>('/auth/phone'),
  sendBindingCode: (phone: string) => http.post<SmsDelivery | null>('/auth/phone/code', { phone }),
  bindPhone: (phone: string, password: string, code?: string) =>
    http.post<PhoneBinding>('/auth/phone/bind', { phone, code, password }),
  changePassword: (currentPassword: string, newPassword: string) =>
    http.post<null>('/auth/password/change', { currentPassword, newPassword }),
  requestPasswordReset: (username: string) => http.post<null>('/auth/password/request-reset', { username }),
  resetPassword: (username: string, resetCode: string, newPassword: string) =>
    http.post<null>('/auth/password/reset', { username, resetCode, newPassword }),
  resetFromNotification: (newPassword: string) =>
    http.post<null>('/auth/password/reset-from-notification', { newPassword }),
  resetApproval: () => http.get<boolean>('/auth/password/reset-approval', undefined, { silent: true }),

  register: (data: RegisterPayload) => http.post<LoginVO>('/auth/register', data),

  /** 当前用户信息：含学生/企业的关联资料（AuthService.currentUser） */
  me: (config?: { silent?: boolean }) => http.get<UserVO>('/auth/me', undefined, config),

  /** 修改学生本人资料，返回更新后的 UserVO */
  updateProfile: (data: {
    realName: string
    major: string
    graduationYear: number
    education: string
  }) => http.put<UserVO>('/students/me', data),

  /**
   * 登出：后端把当前 accessToken 加入黑名单（TokenBlacklist）
   * 返回值 data 为 null，失败也应在前端幂等清理本地凭证
   */
  logout: () => {
    const refreshToken = localStorage.getItem(STORAGE_KEYS.REFRESH)
    return http.post<null>('/auth/logout', refreshToken ? { refreshToken } : {})
  },
}
