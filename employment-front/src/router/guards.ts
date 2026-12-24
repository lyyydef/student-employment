/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 全局前置守卫 · 三段式
 * 🎤 答辩可讲：①文档标题 → ②设备分流（单工程双路由核心机制）
 * → ③鉴权（token 存在性 → 角色白名单），三层职责分明、顺序不可换——
 * 分流必须在鉴权之前，否则手机用户会被踢到 PC 登录页，动线跨端断裂。
 */
import type { NavigationGuardNext, RouteLocationNormalized, Router } from 'vue-router'
import { ElMessage } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import { isMobile } from '@/utils/device'
import { useUserStore } from '@/stores/user'
import { APP_NAME, HOME_BY_ROLE } from '@/constants'
import type { RoleKey } from '@/types/api'

/* ══════════ ② 设备分流映射表（页面路由逐批补全时同步维护）══════════
   PC → H5：移动设备误开 PC 页时跳到对应 H5 页
   H5 → PC：反之。带参数路由（详情页/编辑页）单独用正则拼接 */
const PC_TO_M: Record<string, string> = {
  '/': '/m/home',
  '/help': '/m/help',
  '/jobs': '/m/jobs',
  '/recruit': '/m/recruit',
  '/events': '/m/events',
  '/student/events': '/m/my-events',
  '/student/dashboard': '/m/workbench',
  '/student/jobs': '/m/jobs',
  '/student/resume': '/m/resume',
  '/student/match': '/m/match',
  '/student/career': '/m/career',
  '/student/offers': '/m/offers',
  '/student/agent': '/m/agent',
  '/student/chat': '/m/chat',
  '/student/calendar': '/m/calendar',
  '/student/applications': '/m/applications',
  '/student/insight': '/m/insight',
  '/student/notifications': '/m/notifications',
  '/login': '/m/login', // 未登录时由守卫再补一跳 /m/login?redirect=... 完成移动动线闭环
}

const M_TO_PC: Record<string, string> = {
  '/m/home': '/',
  '/m/help': '/help',
  '/m/jobs': '/jobs',
  '/m/recruit': '/recruit',
  '/m/events': '/events',
  '/m/my-events': '/student/events',
  '/m/login': '/login',
  '/m/resume': '/student/resume',
  '/m/workbench': '/student/dashboard',
  '/m/match': '/student/match',
  '/m/career': '/student/career',
  '/m/offers': '/student/offers',
  '/m/agent': '/student/agent',
  '/m/chat': '/student/chat',
  '/m/calendar': '/student/calendar',
  '/m/applications': '/student/applications',
  '/m/notifications': '/student/notifications',
  '/m/insight': '/student/applications',
  // 「我的」在 H5 是聚合页，PC 没有对应页 → 落到各角色工作台（见 toPcTarget 兜底），
  // 因此这里**不要**配映射，交给下面的按角色兜底。
}

/** 职位详情：PC ↔ H5 双向对应（两个端都有该页面） */
const JOB_DETAIL = /^(?:\/student)?\/jobs\/(\d+)$/
const PUBLIC_DETAIL = /^\/(?:events|companies)\/(\d+)$/
const ROLE_WORKSPACE = /^\/(?:enterprise|admin|teacher)(?:\/|$)/

function toMobileTarget(to: RouteLocationNormalized): string {
  const byTable = PC_TO_M[to.path]
  if (byTable) return byTable
  if (ROLE_WORKSPACE.test(to.path)) return '/m' + to.path
  const detail = JOB_DETAIL.exec(to.path)
  if (detail) return `/m/jobs/${detail[1]}` // 门户/学生职位详情 → H5 职位详情
  if (PUBLIC_DETAIL.test(to.path)) return '/m' + to.path
  return '/m/home'
}

/** H5 → PC：无对应页时按角色回各自工作台（避免把企业账号弹回学生端） */
function toPcTarget(to: RouteLocationNormalized, roleKey: RoleKey | null): string {
  const detail = /^\/m\/jobs\/(\d+)$/.exec(to.path)
  if (detail) return `/jobs/${detail[1]}`
  if (PUBLIC_DETAIL.test(to.path.slice(2))) return to.path.slice(2)
  if (ROLE_WORKSPACE.test(to.path.slice(2))) return to.path.slice(2)
  const byTable = M_TO_PC[to.path]
  if (byTable) return byTable
  // ⚠️ 兜底顺序很重要：**先按角色回工作台，再回门户首页**。
  //    因为未登录用户被弹到 /student/dashboard 时，鉴权守卫会补一跳 /login?redirect=...，
  //    比直接扔回首页更符合"我点了'我的'，那就先登录"的直觉。
  return roleKey ? (HOME_BY_ROLE[roleKey] ?? '/') : '/student/dashboard'
}

export function setupGuards(router: Router) {
  router.beforeEach((to, _from, next: NavigationGuardNext) => {
    /* ── ① 浏览器标题 ── */
    document.title = to.meta.title ? `${to.meta.title} · ${APP_NAME}` : APP_NAME
    if (to.name === 'demo-sms') return next()

    const userStore = useUserStore()
    const mobile = isMobile()

    if ((to.path === '/' || to.path === '/m/home') && to.hash === '#recruit') {
      return next({ path: mobile ? '/m/recruit' : '/recruit', query: to.query, replace: true })
    }

    /* ── ② 设备分流 🎤 ──
       支持 ?pc=1 / ?mobile=1 强制覆盖（utils/device.ts），
       只在路径确实需要跨端时才 replace，避免自身重定向死循环。 */
    if (mobile && !to.path.startsWith('/m') && to.name !== 'not-found') {
      const target = toMobileTarget(to)
      if (target !== to.path) return next({ path: target, query: to.query, hash: to.hash, replace: true })
    }
    if (!mobile && to.path.startsWith('/m')) {
      const target = toPcTarget(to, userStore.roleKey)
      if (target !== to.path) return next({ path: target, query: to.query, hash: to.hash, replace: true })
    }

    /* ── ③ 鉴权 ── */
    if (to.meta.public) return next()

    if (!userStore.isLoggedIn) {
      // 🎤 未登录落地页按设备分流：手机端踢到 H5 登录页（而非 PC 登录页），
      //   保证"浏览 → 详情 → 投递 → 登录 → 回来"的移动动线不跨端断裂。
      //   redirect 只保留站内路径，避免把 /login 自身再套进 query 形成跳转环。
      const redirect = to.fullPath.startsWith('/login') || to.fullPath.startsWith('/m/login')
        ? undefined
        : to.fullPath
      return next({
        path: mobile ? '/m/login' : '/login',
        query: redirect ? { redirect } : {},
      })
    }

    // 角色白名单：收集 matched 链上所有 meta.roles（父路由声明即对子路由生效）
    const required = to.matched.flatMap((r) => (r.meta.roles as RoleKey[] | undefined) ?? [])
    if (required.length && !userStore.hasRole(required)) {
      ElMessage.warning('当前账号无权访问该页面')
      const home = userStore.roleKey ? HOME_BY_ROLE[userStore.roleKey] : '/'
      // 弹回自己端首页；若首页就是目标（理论上不会）则放行避免死循环
      if (home !== to.path) return next({ path: home, replace: true })
    }

    return next()
  })
}
