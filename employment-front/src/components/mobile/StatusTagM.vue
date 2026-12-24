<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed } from 'vue'
import { STATUS_THEME } from '@/constants'

/**
 * H5 状态标签（Vant）
 *
 * 🎤 答辩可讲：「单表驱动双端」的兑现 ——
 *   本组件与 PC 的 `components/StatusTag.vue` **读同一张 STATUS_THEME**
 *   （constants.ts）。新增一个业务状态只需要在那张表里加一行，
 *   两端标签的颜色与文案自动同步，不会出现"PC 是蓝、H5 是灰"的不一致。
 *
 * 展示优先级同样是：后端 desc > 表内 label > 原始枚举名
 * （后端的中文描述才是权威口径，例如面试状态叫"待确认邀约"）。
 *
 * ⚠️ 属性名映射要留意，PC 与 H5 的语义是对称但不同名的：
 *   PC  `effect="dark"`  ↔  H5  `plain={false}`
 *   所以 STATUS_THEME 里只存一个中性的 `solid` 布尔，由两端各自翻译。
 */
const props = defineProps<{
  status: string
  /** 后端返回的中文描述 */
  desc?: string | null
  size?: 'medium' | 'large'
}>()

const theme = computed(
  () => STATUS_THEME[props.status] ?? { ep: 'info' as const, vant: 'default' as const },
)

const text = computed(() => props.desc || theme.value.label || props.status)
</script>

<template>
  <van-tag :type="theme.vant" :plain="!theme.solid" :size="size ?? 'medium'" class="status-m">
    {{ text }}
  </van-tag>
</template>

<style scoped lang="scss">
.status-m {
  flex-shrink: 0;
  --van-tag-primary-color: var(--status-blue);
}
</style>
