<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { applicationsApi, type ApplicationInsight } from '@/api/application'

/**
 * 投递策略教练。
 * 口径以后端为准：样本不足只展示 insufficientHint，不在前端再算一套比例。
 * timingInsight.platformWide 为 true 时必须标明「平台对照」，避免被当成个人数据。
 */
const props = withDefaults(defineProps<{ embedded?: boolean }>(), { embedded: false })
const loading = ref(true)
const failed = ref(false)
const insight = ref<ApplicationInsight | null>(null)

async function load() {
  loading.value = true
  failed.value = false
  try {
    insight.value = await applicationsApi.insight()
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

onMounted(load)

const showStats = computed(() => insight.value?.dataSufficient === true)

function hours(value: number | null | undefined): string {
  if (value == null) return '—'
  if (value < 1) return `${Math.round(value * 60)} 分钟`
  if (value < 48) return `${value.toFixed(1)} 小时`
  return `${(value / 24).toFixed(1)} 天`
}

function pct(value: number | null | undefined): string {
  return value == null ? '—' : `${value.toFixed(1)}%`
}

const funnelSteps = computed(() => {
  const f = insight.value?.funnel
  if (!f) return []
  const base = Math.max(f.applied, 1)
  return [
    { label: '已投递', value: f.applied, width: 100 },
    { label: '已查看', value: f.viewed, width: Math.round((f.viewed / base) * 100) },
    { label: '进入面试', value: f.interviewed, width: Math.round((f.interviewed / base) * 100) },
    { label: '已录用', value: f.hired, width: Math.round((f.hired / base) * 100) },
  ]
})

const maxReject = computed(() =>
  Math.max(1, ...(insight.value?.rejectReasons ?? []).map((r) => r.count)),
)
</script>

<template>
  <section v-loading="loading" class="coach" :class="{ embedded: props.embedded }" aria-label="投递策略教练">
    <header v-if="!props.embedded" class="head">
      <div>
        <h3>投递策略教练</h3>
        <p v-if="insight">基于你的 {{ insight.sampleSize }} 条投递</p>
      </div>
      <span v-if="insight?.quotaToday" class="quota">
        今日还可投 {{ insight.quotaToday.remaining }} / {{ insight.quotaToday.limit }}
      </span>
    </header>

    <el-alert
      v-if="failed"
      type="warning"
      :closable="false"
      show-icon
      title="洞察暂时加载失败，投递记录不受影响"
    >
      <el-button link type="primary" @click="load">重试</el-button>
    </el-alert>

    <el-alert
      v-else-if="insight && !showStats"
      type="info"
      :closable="false"
      show-icon
      :title="insight.insufficientHint || '投递记录还太少，暂时给不出可靠结论'"
    />

    <template v-else-if="showStats && insight">
      <div class="grid">
        <article class="block">
          <h4>我的转化漏斗</h4>
          <div v-for="step in funnelSteps" :key="step.label" class="funnel-row">
            <span>{{ step.label }}</span>
            <div class="bar"><i :style="{ width: `${Math.max(step.width, step.value ? 4 : 0)}%` }" /></div>
            <b>{{ step.value }}</b>
          </div>
          <p v-if="insight.funnel?.inProgress" class="note">
            还有 {{ insight.funnel.inProgress }} 条正在推进（面试中或待确认 Offer）
          </p>
        </article>

        <article class="block">
          <h4>企业查看速度</h4>
          <template v-if="insight.viewLatency && insight.viewLatency.samples > 0">
            <p class="big">{{ hours(insight.viewLatency.medianHours) }}</p>
            <p class="note">中位耗时 · {{ insight.viewLatency.samples }} 条被查看的投递</p>
            <p class="note">
              最快 {{ hours(insight.viewLatency.fastestHours) }} · 最慢 {{ hours(insight.viewLatency.slowestHours) }}
            </p>
          </template>
          <p v-else class="note">还没有企业查看记录，暂时算不出响应速度</p>
        </article>
      </div>

      <article v-if="insight.interviewRounds.length" class="block">
        <h4>面试轮次通过率</h4>
        <div class="rounds">
          <div v-for="round in insight.interviewRounds" :key="round.round" class="round">
            <span>{{ round.roundName }}</span>
            <b>{{ pct(round.passRate) }}</b>
            <small>{{ round.advanced }} / {{ round.reached }} 通过</small>
          </div>
        </div>
      </article>

      <article v-if="insight.rejectReasons.length" class="block">
        <h4>被拒原因</h4>
        <div v-for="reason in insight.rejectReasons" :key="reason.reason" class="reason">
          <span>{{ reason.reasonDesc || reason.reason }}</span>
          <div class="bar"><i :style="{ width: `${(reason.count / maxReject) * 100}%` }" /></div>
          <b>{{ reason.count }}</b>
        </div>
      </article>

      <article v-if="insight.timingInsight" class="block platform">
        <h4>
          投递时机对照
          <el-tag size="small" effect="plain" type="info">平台数据，不是你个人的</el-tag>
        </h4>
        <p class="note">{{ insight.timingInsight.conclusion || '平台样本还不足以给出时机结论' }}</p>
        <div class="buckets">
          <div v-for="bucket in insight.timingInsight.buckets" :key="bucket.label" class="bucket">
            <span>{{ bucket.label }}</span>
            <b>{{ pct(bucket.viewRate) }}</b>
            <small>{{ bucket.viewed }} / {{ bucket.applied }}</small>
          </div>
        </div>
      </article>
    </template>
  </section>
</template>

<style scoped lang="scss">
.coach {
  margin-bottom: 16px;
  padding: 16px 18px;
  background: #fff;
  border: 1px solid $border;
  border-radius: $radius;

  &.embedded {
    margin: 0;
    padding: 0;
    background: transparent;
    border: 0;
  }
}

.head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;

  h3 {
    margin: 0;
    font-size: 16px;
    color: $ink;
  }

  p,
  .quota {
    margin: 4px 0 0;
    font-size: 12.5px;
    color: $text-muted;
  }
}

.grid {
  display: grid;
  grid-template-columns: 1.4fr 1fr;
  gap: 12px;

  @media (max-width: 860px) {
    grid-template-columns: 1fr;
  }
}

.block {
  margin-top: 12px;
  padding: 12px;
  background: $bg-page;
  border-radius: $radius-sm;

  h4 {
    display: flex;
    align-items: center;
    gap: 8px;
    margin: 0 0 10px;
    font-size: 13.5px;
    color: $ink;
  }
}

.funnel-row,
.reason,
.bucket,
.round {
  display: grid;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
  font-size: 12.5px;
  color: $text-secondary;
}

.funnel-row,
.reason {
  grid-template-columns: 64px 1fr 28px;
}

.bar {
  height: 8px;
  overflow: hidden;
  background: $border-light;
  border-radius: 99px;

  i {
    display: block;
    height: 100%;
    background: $primary;
    border-radius: inherit;
  }
}

.big {
  margin: 0;
  font-size: 28px;
  font-weight: 700;
  color: $primary;
}

.note,
small {
  color: $text-muted;
  font-size: 12px;
}

.rounds,
.buckets {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(120px, 1fr));
  gap: 8px;
}

.round,
.bucket {
  grid-template-columns: 1fr;
  gap: 2px;
  padding: 8px;
  background: #fff;
  border-radius: $radius-sm;

  b {
    color: $ink;
    font-size: 16px;
  }
}

.platform {
  border: 1px dashed $border;
  background: #fff;
}
</style>
