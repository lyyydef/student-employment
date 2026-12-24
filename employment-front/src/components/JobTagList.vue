<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed } from 'vue'
import type { JobTag, JobVO } from '@/api/job'
import { jobTagQuery, jobTagTypeLabel } from '@/utils/jobSearch'

const props = defineProps<{
  job: Pick<JobVO, 'tags' | 'major'>
  searchTo: string
  compact?: boolean
}>()

const tags = computed<JobTag[]>(() => {
  const available = props.job.tags ?? (props.job.major && props.job.major !== '不限'
    ? [{ type: 'MAJOR', label: props.job.major, value: props.job.major }]
    : [])
  if (!props.compact) return available
  return [
    ...available.filter(tag => tag.type === 'ROLE').slice(0, 1),
    ...available.filter(tag => tag.type === 'SKILL').slice(0, 2),
    ...available.filter(tag => tag.type === 'MAJOR').slice(0, 1),
  ]
})
</script>

<template>
  <ul v-if="tags.length" class="job-tags" aria-label="职位标签">
    <li v-for="tag in tags" :key="tag.type + ':' + tag.value">
      <router-link
        :to="{ path: searchTo, query: jobTagQuery(tag) }"
        :data-type="tag.type"
        :title="jobTagTypeLabel[tag.type] + ' · ' + tag.label"
      >{{ tag.label }}</router-link>
    </li>
  </ul>
</template>

<style scoped>
.job-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  min-width: 0;
  list-style: none;
}
.job-tags li { min-width: 0; max-width: 100%; }
.job-tags a {
  position: relative;
  z-index: 1;
  display: block;
  max-width: min(160px, 100%);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  padding: 2px 7px;
  border: 1px solid var(--career-line);
  border-radius: 5px;
  background: #fff;
  color: var(--career-muted);
  font-size: 11px;
  line-height: 1.55;
}
.job-tags a[data-type=ROLE] { background: var(--surface); color: var(--primary); }
.job-tags a[data-type=SKILL] { background: var(--career-paper); color: var(--accent); }
.job-tags a:hover { border-color: var(--accent); text-decoration: underline; text-underline-offset: 2px; }
.job-tags a:focus-visible { outline: 2px solid var(--primary); outline-offset: 2px; }
</style>
