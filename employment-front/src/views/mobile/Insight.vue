<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  applicationsApi,
  type ApplicationInsight,
  type MajorInsight,
  type ResumeEffect,
} from '@/api/application'

const router = useRouter()
const loading = ref(true)
const insight = ref<ApplicationInsight | null>(null)
const major = ref<MajorInsight | null>(null)
const effect = ref<ResumeEffect | null>(null)

function hours(value: number | null | undefined): string {
  if (value == null) return '—'
  if (value < 1) return `${Math.round(value * 60)} 分钟`
  if (value < 48) return `${value.toFixed(1)} 小时`
  return `${(value / 24).toFixed(1)} 天`
}

function pct(value: number | null | undefined): string {
  return value == null ? '—' : `${value.toFixed(1)}%`
}

onMounted(async () => {
  try {
    const [insightRes, majorRes, effectRes] = await Promise.allSettled([
      applicationsApi.insight(),
      applicationsApi.majorInsight(),
      applicationsApi.resumeEffect(),
    ])
    if (insightRes.status === 'fulfilled') insight.value = insightRes.value
    if (majorRes.status === 'fulfilled') major.value = majorRes.value
    if (effectRes.status === 'fulfilled') effect.value = effectRes.value
  } finally {
    loading.value = false
  }
})
</script>

<template>
  <div class="m-insight">
    <van-nav-bar title="投递分析" left-arrow fixed placeholder @click-left="router.push('/m/profile')" />
    <van-loading v-if="loading" class="loading">加载中…</van-loading>

    <template v-else>
      <section class="card">
        <h3>投递策略</h3>
        <p v-if="insight && !insight.dataSufficient" class="note">
          {{ insight.insufficientHint || '投递记录还太少，暂时给不出可靠结论' }}
        </p>
        <template v-else-if="insight">
          <p class="line"><span>已投递</span><b>{{ insight.funnel?.applied ?? 0 }}</b></p>
          <p class="line"><span>已查看</span><b>{{ insight.funnel?.viewed ?? 0 }}</b></p>
          <p class="line"><span>进入面试</span><b>{{ insight.funnel?.interviewed ?? 0 }}</b></p>
          <p class="line"><span>已录用</span><b>{{ insight.funnel?.hired ?? 0 }}</b></p>
          <p class="note">企业查看中位耗时 {{ hours(insight.viewLatency?.medianHours) }}</p>
          <p v-if="insight.timingInsight" class="note">
            平台对照：{{ insight.timingInsight.conclusion || '样本还不足以给出时机结论' }}
          </p>
        </template>
        <p v-else class="note">暂时加载失败</p>
      </section>

      <section v-if="major" class="card">
        <h3>{{ major.major || '同专业' }}同学的去向</h3>
        <p v-if="!major.dataSufficient" class="note">{{ major.hint }}</p>
        <template v-else>
          <p class="note">{{ major.peerCount }} 位同学 · {{ major.sampleSize }} 条投递 · 不含你本人</p>
          <p v-for="item in major.topCompanies" :key="item.name" class="line">
            <span>{{ item.name }}</span><b>{{ item.count }}</b>
          </p>
        </template>
      </section>

      <section v-if="effect" class="card">
        <h3>简历效果</h3>
        <p v-if="!effect.comparable" class="note">{{ effect.hint }}</p>
        <template v-else>
          <p v-if="effect.viewRateDelta != null" class="note">
            较新一份比上一份{{ effect.viewRateDelta >= 0 ? '高' : '低' }}
            {{ Math.abs(effect.viewRateDelta).toFixed(1) }} 个百分点
          </p>
          <p v-for="item in effect.resumes" :key="item.resumeId" class="line">
            <span>{{ item.title }}</span>
            <b>{{ pct(item.viewRate) }}</b>
          </p>
        </template>
      </section>
    </template>
  </div>
</template>

<style scoped lang="scss">
.loading {
  display: flex;
  justify-content: center;
  margin-top: 32px;
}

.card {
  margin: 12px;
  padding: 14px;
  background: #fff;
  border-radius: 10px;

  h3 {
    margin: 0;
    font-size: 15px;
  }
}

.line {
  display: flex;
  justify-content: space-between;
  margin: 8px 0 0;
  font-size: 13px;
}

.note {
  margin: 8px 0 0;
  color: #909399;
  font-size: 12.5px;
  line-height: 1.5;
}
</style>
