<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed } from 'vue'

/**
 * 匹配分圆环
 *
 * 🎤 答辩可讲：这种简单环形用 CSS `conic-gradient` 实现，**不引图表库**——
 *   ECharts 留给管理端看板那种多维图表；只为画一个进度环而加载 ECharts
 *   是典型的"用大炮打蚊子"。整个组件 0 依赖、约 30 行样式。
 *
 * 配色跟随后端给出的分数区间：≥60 绿（高度匹配）/ ≥30 蓝（可考虑）/ 其余灰。
 */
const props = withDefaults(
  defineProps<{
    score: number
    size?: number
    /** 环的粗细（px） */
    thickness?: number
  }>(),
  { size: 76, thickness: 6 },
)

const pct = computed(() => Math.max(0, Math.min(100, Math.round(props.score))))

const ringColor = computed(() => {
  if (pct.value >= 60) return 'var(--accent)'
  if (pct.value >= 30) return 'var(--primary)'
  return 'var(--text-muted)'
})

const ringStyle = computed(() => ({
  width: `${props.size}px`,
  height: `${props.size}px`,
  // 圆环本体：已得分角度用主色，剩余部分用浅灰
  background: `conic-gradient(${ringColor.value} ${pct.value * 3.6}deg, var(--border) 0deg)`,
}))

const innerStyle = computed(() => {
  const inset = `${props.thickness}px`
  return { inset }
})
</script>

<template>
  <div class="ring" :style="ringStyle">
    <div class="inner" :style="innerStyle">
      <b :style="{ color: ringColor }">{{ pct }}</b>
      <span>分</span>
    </div>
  </div>
</template>

<style scoped lang="scss">
.ring {
  position: relative;
  border-radius: 50%;
  flex-shrink: 0;
}

.inner {
  position: absolute;
  border-radius: 50%;
  background: #fff;
  display: grid;
  place-items: center;
  align-content: center;
  line-height: 1;

  b {
    font-size: 19px;
    font-weight: 700;
    font-variant-numeric: tabular-nums;
  }

  span {
    margin-top: 2px;
    font-size: 10px;
    color: $text-muted;
  }
}
</style>
