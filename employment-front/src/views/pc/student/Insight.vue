<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { onMounted, ref } from 'vue'
import ApplicationCoach from '@/components/ApplicationCoach.vue'
import { applicationsApi, type MajorInsight, type ResumeEffect } from '@/api/application'

const major = ref<MajorInsight | null>(null)
const effect = ref<ResumeEffect | null>(null)

onMounted(async () => {
  const [majorRes, effectRes] = await Promise.allSettled([
    applicationsApi.majorInsight(),
    applicationsApi.resumeEffect(),
  ])
  if (majorRes.status === 'fulfilled') major.value = majorRes.value
  if (effectRes.status === 'fulfilled') effect.value = effectRes.value
})
</script>

<template>
  <div class="insight-page">
    <header class="page-head">
      <h2>投递分析</h2>
      <p>只展示后端算好的结果。样本不够时只给说明，不在这里另算比例。</p>
    </header>

    <ApplicationCoach />

    <section v-if="major" class="card" aria-label="同专业就业情报">
      <header>
        <b>{{ major.major || '同专业' }}同学的去向</b>
        <span v-if="major.dataSufficient">{{ major.peerCount }} 位同学 · {{ major.sampleSize }} 条投递 · 不含你本人</span>
      </header>
      <p v-if="!major.dataSufficient" class="note">{{ major.hint }}</p>
      <div v-else class="split">
        <article>
          <h3>投递最多的企业</h3>
          <p v-for="item in major.topCompanies" :key="item.name">{{ item.name }} <b>{{ item.count }}</b></p>
          <p v-if="!major.topCompanies.length" class="note">暂无</p>
        </article>
        <article>
          <h3>拿到 Offer 较多的职位</h3>
          <p v-for="item in major.topOfferJobs" :key="item.name">{{ item.name }} <b>{{ item.count }}</b></p>
          <p v-if="!major.topOfferJobs.length" class="note">同专业还没有 Offer 样本</p>
        </article>
      </div>
    </section>

    <section v-if="effect" class="card" aria-label="简历效果对比">
      <header>
        <b>简历效果</b>
        <span v-if="effect.comparable && effect.viewRateDelta != null">
          较新一份比上一份{{ effect.viewRateDelta >= 0 ? '高' : '低' }}
          {{ Math.abs(effect.viewRateDelta).toFixed(1) }} 个百分点
        </span>
      </header>
      <p v-if="!effect.comparable" class="note">{{ effect.hint }}</p>
      <p v-for="item in effect.resumes" v-else :key="item.resumeId" class="resume-row">
        <span>{{ item.title }}</span>
        <b>{{ item.viewRate == null ? '—' : `${item.viewRate.toFixed(1)}%` }}</b>
        <small>{{ item.viewed }} / {{ item.applied }} 被查看{{ item.enough ? '' : ' · 样本不足' }}</small>
      </p>
    </section>
  </div>
</template>

<style scoped lang="scss">
.page-head {
  margin-bottom: 16px;

  h2 {
    margin: 0;
    font-size: 20px;
  }

  p {
    margin: 6px 0 0;
    color: $text-muted;
    font-size: 13px;
  }
}

.card {
  margin-bottom: 16px;
  padding: 16px 18px;
  background: #fff;
  border: 1px solid $border;
  border-radius: $radius;

  header {
    display: flex;
    align-items: baseline;
    gap: 10px;

    span {
      color: $text-muted;
      font-size: 12.5px;
    }
  }

  h3 {
    margin: 0 0 8px;
    font-size: 14px;
  }
}

.note,
.card p {
  margin: 8px 0 0;
  color: $text-muted;
  font-size: 13px;
}

.split {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
  margin-top: 12px;
}

.resume-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

@media (max-width: 720px) {
  .split {
    grid-template-columns: 1fr;
  }
}
</style>
