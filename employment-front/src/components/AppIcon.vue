<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, markRaw, type Component, type CSSProperties } from 'vue'
import { ElIcon } from 'element-plus'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'

const ICONS = markRaw(ElementPlusIconsVue as unknown as Record<string, Component>)

type Props = {
  /**
   * 图标名：
   * 支持 'Edit'、'edit'、'arrow-down-bold'、'el-icon-edit'
   */
  name?: string

  /**
   * 直接传组件对象，优先级最高。
   * 可用于非 Element Plus 图标或本地 SVG 组件。
   */
  icon?: Component

  /** el-icon 属性 */
  size?: number | string
  color?: string

  /** 是否旋转 loading，等价于额外 class is-loading */
  loading?: boolean

  /** 找不到图标时的兜底名，默认 WarningFilled */
  fallback?: string

  /**
   * true 时不包 el-icon，直接渲染 SVG。
   * 此时 size/color 只通过 style 传递，适合完全自定义场景。
   */
  raw?: boolean
}

const props = withDefaults(defineProps<Props>(), {
  name: '',
  icon: undefined,
  size: undefined,
  color: undefined,
  loading: false,
  fallback: 'WarningFilled',
  raw: false,
})

function normalizeIconName(input: string) {
  const str = input
    .trim()
    .replace(/^(el-?icon|i)-/i, '') // el-icon-edit / icon-edit / i-edit
    .trim()

  if (!str) return ''

  // 已经是 PascalCase：Edit / ArrowDownBold
  if (/^[A-Z]/.test(str) && !/[-_\s]/.test(str)) return str

  // edit -> Edit
  // arrow-down-bold -> ArrowDownBold
  return str
    .split(/[-_\s]+/)
    .filter(Boolean)
    .map(part => part.charAt(0).toUpperCase() + part.slice(1))
    .join('')
}

const resolved = computed<Component>(() => {
  if (props.icon) return props.icon

  const name = normalizeIconName(props.name)
  return ICONS[name] ?? ICONS[normalizeIconName(props.fallback)] ?? ICONS.WarningFilled
})

const rawStyle = computed<CSSProperties>(() => {
  const style: CSSProperties = {
    width: '1em',
    height: '1em',
    fill: 'currentColor',
  }

  if (typeof props.size === 'number') {
    style.width = `${props.size}px`
    style.height = `${props.size}px`
  } else if (typeof props.size === 'string') {
    style.width = props.size
    style.height = props.size
  }

  if (props.color) style.color = props.color
  return style
})
</script>

<template>
  <el-icon
    v-if="!raw"
    :size="size"
    :color="color"
    :class="{ 'is-loading': loading }"
  >
    <component :is="resolved" />
  </el-icon>

  <component
    v-else
    :is="resolved"
    :style="rawStyle"
  />
</template>