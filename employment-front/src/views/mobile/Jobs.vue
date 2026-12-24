<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import JobCard from '@/components/JobCard.vue'
import JobSearchBox from '@/components/JobSearchBox.vue'
import { jobsApi, type JobSuggestion, type JobVO } from '@/api/job'
import { jobTagQuery, readJobFilters } from '@/utils/jobSearch'

const route = useRoute()
const router = useRouter()
const filters = computed(() => readJobFilters(route.query))
const list = ref<JobVO[]>([])
const loading = ref(false)
const finished = ref(false)
const refreshing = ref(false)
const total = ref(0)
const keyword = ref(filters.value.keyword)
const tagLabel = computed(() => filters.value.major || (filters.value.tag
  ? (typeof route.query.label === 'string' ? route.query.label : filters.value.tag)
  : ''))
const sortValue = ref<'default' | 'salary'>('default')
const sortOptions = [
  { text: '最新发布', value: 'default' },
  { text: '薪资下限从高到低', value: 'salary' },
]
const pageSize = ref(12)
const pageSizeOptions = [12, 20, 50, 100].map((size) => ({ text: `每次加载 ${size} 条`, value: size }))
let pageNum = 1
let request: AbortController | undefined

async function loadMore() {
  if (request) return
  const current = new AbortController()
  request = current
  loading.value = true
  try {
    const res = await jobsApi.list({
      pageNum,
      pageSize: pageSize.value,
      ...filters.value,
      sortField: sortValue.value === 'salary' ? 'salary' : 'createTime',
      sortOrder: 'desc',
    }, current.signal)
    if (current.signal.aborted) return
    total.value = res.total
    list.value = pageNum === 1 ? res.list : [...list.value, ...res.list]
    pageNum += 1
    finished.value = list.value.length >= res.total || res.list.length === 0
  } catch {
    if (!current.signal.aborted) finished.value = true
  } finally {
    if (request === current) {
      request = undefined
      loading.value = false
      refreshing.value = false
    }
  }
}

function resetAndLoad() {
  request?.abort()
  request = undefined
  pageNum = 1
  finished.value = false
  list.value = []
  total.value = 0
  void loadMore()
}

function applyQuery(query: LocationQueryRaw) {
  const location = { path: '/m/jobs', query }
  if (router.resolve(location).fullPath === route.fullPath) {
    resetAndLoad()
  } else {
    void router.push(location)
  }
}

function search(text: string) {
  const query = { ...route.query }
  if (text) query.kw = text
  else delete query.kw
  applyQuery(query)
}

function selectSuggestion(suggestion: JobSuggestion) {
  if (suggestion.type === 'JOB') {
    void router.push('/m/jobs/' + suggestion.jobId)
  } else {
    applyQuery(jobTagQuery(suggestion))
  }
}

watch(filters, () => {
  keyword.value = filters.value.keyword
  resetAndLoad()
}, { immediate: true })

onBeforeUnmount(() => request?.abort())
</script>

<template>
  <div class="m-jobs">
    <header class="m-jobs-head">
      <h1>职位大厅</h1>
      <JobSearchBox v-model="keyword" @search="search" @select="selectSuggestion" />
    </header>

    <!-- 🎤 排序下拉（sticky 吸顶）：6.md 自检第 4 条「搜索 + 切最新发布 → 列表重置重拉」 -->
    <van-sticky>
      <van-dropdown-menu class="sort-bar">
        <van-dropdown-item v-model="sortValue" :options="sortOptions" @change="resetAndLoad" />
        <van-dropdown-item v-model="pageSize" :options="pageSizeOptions" @change="resetAndLoad" />
      </van-dropdown-menu>
    </van-sticky>

    <JobFilters class="mobile-filters" @apply="applyQuery" />
    <div class="count">
      <span v-if="total || tagLabel || filters.keyword">共 {{ total }} 个在招职位</span>
      <span v-if="tagLabel" class="active-filter">{{ tagLabel }}</span>
      <button v-if="tagLabel || filters.keyword" type="button" @click="applyQuery({})">清除筛选</button>
    </div>

    <van-pull-refresh v-model="refreshing" @refresh="resetAndLoad">
      <van-list
        v-model:loading="loading"
        :finished="finished"
        finished-text="没有更多了"
        :immediate-check="false"
        @load="loadMore"
      >
        <JobCard
          v-for="j in list"
          :key="j.id"
          :job="j"
          :link-to="'/m/jobs/' + j.id"
          search-to="/m/jobs"
          class="mobile-job"
        />
      </van-list>

      <van-empty
        v-if="!loading && !list.length"
        :description="filters.keyword || tagLabel ? '没有匹配的职位，换个关键词或标签试试' : '暂无在招职位'"
      />
    </van-pull-refresh>
  </div>
</template>

<style scoped>
.m-jobs {
  min-height: 100vh;
  background: var(--career-paper);
  padding-bottom: 20px;
}
.m-jobs-head {
  position: relative;
  z-index: 2;
  padding: 24px 14px 13px;
  background: linear-gradient(115deg, var(--career-night), #203b63);
  color: #fff;
}
.m-jobs-head h1 { margin: 0 0 12px 2px; font-size: 28px; letter-spacing: -.04em; }
.count { display: flex; align-items: center; flex-wrap: wrap; gap: 7px; padding: 10px 14px; color: var(--career-muted); font-size: 13px; }
.count button { border: 0; background: transparent; color: var(--primary); font: inherit; text-decoration: underline; cursor: pointer; }
.active-filter { padding: 2px 6px; border-radius: 4px; background: var(--surface); color: var(--primary); }
.mobile-job { margin: 0 12px 10px; }
.mobile-filters { margin: 12px 14px 0; }
</style>
