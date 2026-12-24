/// <reference types="vite/client" />
/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */

declare module '*.vue' {
  import type { DefineComponent } from 'vue'
  const component: DefineComponent<{}, {}, any>
  export default component
}