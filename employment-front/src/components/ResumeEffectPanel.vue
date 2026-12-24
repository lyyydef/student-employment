<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import type { ResumeEffect } from '@/api/application'
defineProps<{ effect: ResumeEffect | null }>()
</script>

<template>
    <section v-if="effect" class="effect" aria-label="简历效果对比">
      <div class="effect-head">
        <b>简历投递已读率对比</b>
        <span v-if="effect.comparable && effect.viewRateDelta != null">
          最近两份样本达标简历的已读率差异：较新一份{{ effect.viewRateDelta >= 0 ? '高' : '低' }}
          {{ Math.abs(effect.viewRateDelta).toFixed(1) }} 个百分点
        </span>
      </div>
      <p>不同职位、企业和投递时间都会影响已读率；此对比不代表 AI 修改带来的提升。</p>
      <p v-if="!effect.comparable">{{ effect.hint }}</p>
      <div v-else class="effect-list">
        <p v-for="item in effect.resumes" :key="item.resumeId">
          <span>{{ item.title }}</span>
          <b v-if="item.viewRate != null">{{ item.viewRate.toFixed(1) }}%</b>
          <b v-else>—</b>
          <small>{{ item.viewed }} / {{ item.applied }} 被查看{{ item.enough ? '' : ' · 样本不足' }}</small>
        </p>
      </div>
    </section>
</template>

<style scoped lang="scss">
.effect {
  margin-top: 16px;
  padding: 14px 16px;
  background: #fff;
  border: 1px solid $border;
  border-radius: $radius;

  p {
    margin: 6px 0 0;
    color: $text-muted;
    font-size: 13px;
  }
}

.effect-head,
.effect-list p {
  display: flex;
  align-items: center;
  gap: 10px;
}

.effect-head span,
.effect-list small {
  color: $text-muted;
  font-size: 12.5px;
}

</style>
