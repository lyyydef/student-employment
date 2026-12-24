/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import 'vue-router'

/**
 * 路由 meta 类型增强
 * 🎤 答辩可讲：react-router 之外，vue-router 的 meta 是 any 类型，
 *    这里用模块增强把它收敛成强类型——写错 meta 字段名会在
 *    vue-tsc --noEmit 阶段直接报错，而不是运行时静默失效。
 */
declare module 'vue-router' {
  interface RouteMeta {
    /** 浏览器标题（guards.ts 统一拼装） */
    title?: string
    /** 是否公开：true 时守卫不做登录校验（门户/登录页/公告） */
    public?: boolean
    /** 角色白名单：父路由声明即对子路由生效（guards 收集 matched 链） */
    roles?: string[]
    /** 交付批次标注：骨架期占位页用于提示"计划于批次 N 交付" */
    batch?: string
  }
}
