/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import type { LoginVO, RoleKey, UserVO } from '@/types/api'
import { STORAGE_KEYS } from '@/constants'

/**
 * 用户会话仓库
 *
 * Token 持久化在 request.ts 的 tokenBox（localStorage），
 * 本 store 只持有「我是谁」（UserVO），单一职责不交叉。
 * 🎤 答辩可讲：token 与 profile 分属两层——token 是"通行证"由请求层管，
 *    profile 是"身份"由视图层管；刷新队列静默续期时不打扰任何视图状态。
 */
function readProfile(): UserVO | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEYS.USER)
    return raw ? (JSON.parse(raw) as UserVO) : null
  } catch {
    return null
  }
}

export const useUserStore = defineStore('user', () => {
  const profile = ref<UserVO | null>(readProfile())

  const roleKey = computed<RoleKey | null>(() => profile.value?.roleKey ?? null)

  // 有凭证即视为"已登录"——token 过期不算未登录，由刷新队列静默续期
  const isLoggedIn = computed(() => !!profile.value && !!localStorage.getItem(STORAGE_KEYS.ACCESS))

  /** 展示名：优先真实姓名 → 企业名 → 用户名 */
  const displayName = computed(
    () => profile.value?.realName || profile.value?.companyName || profile.value?.username || '',
  )

  function setLogin(vo: LoginVO) {
    localStorage.setItem(STORAGE_KEYS.ACCESS, vo.accessToken)
    localStorage.setItem(STORAGE_KEYS.REFRESH, vo.refreshToken)
    profile.value = vo.user
    localStorage.setItem(STORAGE_KEYS.USER, JSON.stringify(vo.user))
  }

  /** 仅更新身份信息（刷新页面后调 /auth/me 校准，不触碰 token） */
  function setProfile(user: UserVO) {
    profile.value = user
    localStorage.setItem(STORAGE_KEYS.USER, JSON.stringify(user))
  }

  function clearAuth() {
    localStorage.removeItem(STORAGE_KEYS.ACCESS)
    localStorage.removeItem(STORAGE_KEYS.REFRESH)
    localStorage.removeItem(STORAGE_KEYS.USER)
    profile.value = null
  }

  /** 角色白名单判定：required 为空 = 不限角色 */
  function hasRole(required?: string[]) {
    if (!required?.length) return true
    return !!roleKey.value && required.includes(roleKey.value)
  }

  /** 是否为企业身份且资质已通过审核（发布职位的前置条件） */
  const isCompanyApproved = computed(
    () => roleKey.value === 'COMPANY' && profile.value?.companyAuditStatus === 'APPROVED',
  )

  return {
    profile,
    roleKey,
    isLoggedIn,
    displayName,
    isCompanyApproved,
    setLogin,
    setProfile,
    clearAuth,
    hasRole,
  }
})
