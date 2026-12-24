<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed } from 'vue'
import type { JobVO } from '@/api/job'

const props = defineProps<{ job: JobVO }>()
const facts = computed(() => {
  const info = props.job.conditions ?? {}
  return [
    ['工作地点', [info.city, info.address].filter(Boolean).join(' · ')],
    ['工作性质', info.jobType],
    ['学历要求', info.education],
    ['毕业年份', info.graduationYear && info.graduationYear + ' 届'],
    ['招聘名额', info.headcount && `剩余 ${props.job.remainingSlots ?? info.headcount} / ${info.headcount} 人`],
    ['每周出勤', info.daysPerWeek && `${info.daysPerWeek} 天`],
    ['实习时长', info.internMonths && `${info.internMonths} 个月`],
    ['招聘截止', info.deadline],
    ['岗位福利', info.benefits],
  ].filter((item) => item[1])
})
</script>

<template>
  <dl v-if="facts.length" class="job-facts">
    <div v-for="[label, value] in facts" :key="label">
      <dt>{{ label }}</dt><dd>{{ value }}</dd>
    </div>
  </dl>
</template>

<style scoped>
.job-facts { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 220px), 1fr)); gap: 12px 16px;
  padding: 15px; margin-block: 16px; border-radius: 10px; background: var(--career-paper); font-size: 13px; }
.job-facts div { display: flex; align-items: baseline; gap: 12px; }
dt { color: var(--text-muted); flex: none; }
dd { color: var(--ink); overflow-wrap: anywhere; font-weight: 550; }
</style>
