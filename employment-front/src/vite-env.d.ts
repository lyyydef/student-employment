/// <reference types="vite/client" />
/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */

/** 环境变量类型（Vite 只暴露 VITE_ 前缀的变量） */
interface ImportMetaEnv {
  readonly VITE_API_BASE: string
  /** 可选：把 AI 请求单独指向别的网关；默认与 VITE_API_BASE 同源 */
  readonly VITE_AI_BASE?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}

declare module '*.vue' {
  import type { DefineComponent } from 'vue'
  const component: DefineComponent<Record<string, unknown>, Record<string, unknown>, unknown>
  export default component
}
