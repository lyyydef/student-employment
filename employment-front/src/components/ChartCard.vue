<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import type { EChartsCoreOption } from 'echarts/core'
import { useChart } from '@/composables/useChart'

/**
 * 图表卡片（看板页每图一张）
 *
 * 🎤 答辩可讲：把"一图一卡片"做成组件的好处是**生命周期归属清晰**——
 *   每张图自己持有 ECharts 实例，挂载时 init、卸载时 dispose，
 *   不会出现"切走页面后 RO 还在跑、canvas 还占着内存"这类泄漏。
 *   （对应自检项：看板页切走再切回，图表正常重渲染、无报错、无泄漏。）
 *
 * 用法：
 * ```html
 * <ChartCard title="各专业就业率" :height="300" :build="buildMajorChart" :loading="loading" />
 * ```
 * 其中 `build` 是 `() => EChartsCoreOption`（由父组件用取到的数据构造）。
 */
const props = withDefaults(
  defineProps<{
    title: string
    /** 图表高度（px） */
    height?: number
    /** option 构造器；返回 null 表示无数据（走空态） */
    build: () => EChartsCoreOption | null
    loading?: boolean
    /** 副标题 / 口径说明 */
    note?: string
  }>(),
  { height: 300, loading: false },
)

const { el, render, hideLoading } = useChart()
const empty = ref(false)

/** 父组件数据到达后（build 变化 / loading 结束）重新渲染 */
function paint() {
  const option = props.build()
  if (!option) {
    // ⚠️ 空态也要关掉 ECharts 的 loading，否则会同时出现
    //    「加载中」与「暂无数据」两个图标（useChart 在 onMounted 里开了 loading）
    hideLoading()
    empty.value = true
    return
  }
  empty.value = false
  render(option) // render 内部会先 hideLoading
}

onMounted(paint)
watch(() => props.loading, (v) => !v && paint())
// build 是函数，父组件数据变化会重建它 → 依赖它触发重绘
watch(() => props.build, paint)

defineExpose({ repaint: paint })
</script>

<template>
  <el-card shadow="never" class="chart-card" v-loading="loading">
    <template #header>
      <div class="head">
        <b>{{ title }}</b>
        <span v-if="note" class="note">{{ note }}</span>
      </div>
    </template>

    <div v-show="!empty" ref="el" class="chart" :style="{ height: `${height}px` }" />
    <el-empty v-if="empty" description="暂无数据" :image-size="60" :style="{ height: `${height}px` }" />
  </el-card>
</template>

<style scoped lang="scss">
.chart-card {
  @include card;

  :deep(.el-card__header) {
    padding: 13px 18px;
    border-bottom: 1px solid $border-light;
  }

  :deep(.el-card__body) {
    padding: 12px 8px 8px;
  }
}

.head {
  @include flex-between;
  gap: 10px;

  b {
    font-size: 14.5px;
    color: $ink;
  }

  .note {
    font-size: 11.5px;
    color: $text-muted;
    text-align: right;
  }
}

.chart {
  width: 100%;
}
</style>
