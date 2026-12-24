<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed } from 'vue'
import { STATUS_THEME } from '@/constants'

/**
 * 全站统一状态标签（PC 端）
 *
 * 🎤 答辩可讲：「单表驱动双端」——状态的语义色只在 constants.ts 的
 *    STATUS_THEME 里定义一次，PC 的 el-tag 与 H5 的 van-tag（批次六
 *    StatusTagM.vue）共用同一张表。新增一个状态只需要加一行映射，
 *    两端自动同步，不会出现"PC 是蓝、H5 是灰"的不一致。
 *
 * 展示优先级：外部传入的 desc（后端给的中文描述）> STATUS_THEME 的 label > 原始枚举名。
 * 之所以优先用后端的 desc，是因为那才是权威口径（例如面试状态后端叫"待确认邀约"
 * 而我们自己的文案叫"等待学生确认"，学生端应以后端为准）。
 */
const props = defineProps<{
  status: string
  /** 后端返回的中文描述，如 statusDesc / auditStatus 对应文案 */
  desc?: string | null
}>()

const theme = computed(
  () => STATUS_THEME[props.status] ?? { ep: 'info' as const, vant: 'default' as const },
)

const text = computed(() => props.desc || theme.value.label || props.status)
</script>

<template>
  <el-tag :type="theme.ep" :effect="theme.solid ? 'dark' : 'plain'" size="small" class="status-tag">
    {{ text }}
  </el-tag>
</template>

<style scoped lang="scss">
.status-tag {
  flex-shrink: 0;

  &.el-tag--primary {
    --el-tag-text-color: var(--status-blue);
  }
}
</style>
