<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import ListPagination from '@/components/ListPagination.vue'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import { Refresh } from '@element-plus/icons-vue'
import JobCard from '@/components/JobCard.vue'
import JobSearchBox from '@/components/JobSearchBox.vue'
import { jobsApi, type JobSuggestion, type JobVO } from '@/api/job'
import { jobTagQuery, readJobFilters } from '@/utils/jobSearch'

const route = useRoute()
const router = useRouter()
const filters = computed(() => readJobFilters(route.query))
const keyword = ref(filters.value.keyword)
const studentView = computed(() => route.path.startsWith('/student/'))
const sort = ref<'default' | 'new' | 'salary'>('default')
const list = ref<JobVO[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(12)
const loading = ref(false)
let request: AbortController | undefined

const tagLabel = computed(() => filters.value.major || (filters.value.tag
  ? (typeof route.query.label === 'string' ? route.query.label : filters.value.tag)
  : ''))
const hasFilter = computed(() => Boolean(filters.value.keyword || tagLabel.value || sort.value !== 'default'))

async function fetchList() {
  request?.abort()
  const current = new AbortController()
  request = current
  loading.value = true
  try {
    const res = await jobsApi.list({
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      ...filters.value,
      sortField: sort.value === 'salary' ? 'salary' : sort.value === 'new' ? 'createTime' : undefined,
      sortOrder: sort.value === 'default' ? undefined : 'desc',
    }, current.signal)
    if (current.signal.aborted) return
    list.value = res.list
    total.value = res.total
  } catch {
    if (current.signal.aborted) return
    list.value = []
    total.value = 0
  } finally {
    if (request === current) loading.value = false
  }
}

function applyQuery(query: LocationQueryRaw) {
  const location = { path: route.path, query }
  if (router.resolve(location).fullPath === route.fullPath) {
    changeSort()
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
    void router.push(route.path + '/' + suggestion.jobId)
  } else {
    applyQuery(jobTagQuery(suggestion))
  }
}

function reset() {
  sort.value = 'default'
  applyQuery({})
}

function changeSort() {
  pageNum.value = 1
  void fetchList()
}

function changePageSize(size: number) {
  pageSize.value = size
  changeSort()
}

function changePage(page: number) {
  pageNum.value = page
  void fetchList()
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

watch(filters, () => {
  keyword.value = filters.value.keyword
  changeSort()
}, { immediate: true })

onBeforeUnmount(() => request?.abort())
</script>

<template>
  <div class="jobs-page">
    <section class="hero">
      <div class="career-wrap hero-inner">
        <h1>职位大厅</h1>
        <p class="sub">从经过审核的校园招聘职位中，找到适合你的机会。</p>
        <JobSearchBox v-model="keyword" class="searchbar" @search="search" @select="selectSuggestion" />
      </div>
    </section>

    <div class="career-wrap wrap">
      <JobFilters @apply="applyQuery" />
      <!-- 工具栏 -->
      <div class="toolbar">
        <div class="left">
          <el-radio-group v-model="sort" @change="changeSort">
            <el-radio-button value="default">默认排序</el-radio-button>
            <el-radio-button value="new">最新发布</el-radio-button>
            <el-radio-button value="salary">薪资下限从高到低</el-radio-button>
          </el-radio-group>
          <span v-if="hasFilter" class="filter-note">
            <el-tag v-if="tagLabel" effect="plain">{{ tagLabel }}</el-tag>
            <b v-if="filters.keyword">「{{ filters.keyword }}」</b>
            <el-button v-if="hasFilter" link type="primary" :icon="Refresh" @click="reset">
              重置
            </el-button>
          </span>
        </div>
        <span class="count">共 <b>{{ total }}</b> 个结果</span>
      </div>

      <!-- 列表 -->
      <div v-loading="loading" class="list">
        <el-row v-if="list.length" :gutter="16">
          <!-- 🎤 响应式降级第一站：栅格塌缩（:xs 单列 / :sm 两列 / :md 三列），零额外代码 -->
          <el-col v-for="j in list" :key="j.id" :xs="24" :sm="12" :md="8" class="col">
            <JobCard :job="j" :search-to="route.path" :link-to="studentView ? '/student/jobs/' + j.id : undefined" />
          </el-col>
        </el-row>
        <el-empty
          v-else-if="!loading"
          :description="hasFilter ? '没有匹配的职位，换个关键词试试' : '暂无在招职位'"
          :image-size="90"
        >
          <el-button v-if="hasFilter" type="primary" plain @click="reset">清空筛选条件</el-button>
        </el-empty>
      </div>

      <!-- 分页 -->
      <div class="pager">
        <ListPagination
          :current-page="pageNum"
          :page-size="pageSize"
          :total="total"
          :page-sizes="[12, 20, 50, 100]"
          @current-change="changePage"
          @size-change="changePageSize"
        />
      </div>
    </div>
  </div>
</template>

<style scoped lang="scss">
.jobs-page {
  background: var(--career-paper);
  min-height: 100%;
}
.hero {
  background:
    repeating-linear-gradient(119deg, transparent 0 64px, #7daff013 65px, transparent 66px 130px),
    radial-gradient(ellipse at 85% 70%, #243f68, var(--career-night) 72%);
  color: #fff;
  padding-block: clamp(32px, 5vw, 65px);
}

.hero-inner {
  h1 {
    font-size: clamp(34px, 5vw, 64px);
    line-height: 1.12;
    letter-spacing: -.055em;
  }

  .sub {
    margin-top: 14px;
    font-size: 14px;
    color: #d3deef;
  }
}

.searchbar {
  margin-top: 24px;
  max-width: 650px;
}

.wrap {
  padding-top: 22px;
  padding-bottom: 64px;
}

.toolbar {
  @include flex-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 18px;

  .left {
    display: flex;
    align-items: center;
    gap: 14px;
    flex-wrap: wrap;
  }

  .filter-note {
    display: inline-flex;
    align-items: center;
    gap: 4px;
    font-size: 13px;
    color: $text-secondary;

    b {
      color: $primary;
    }
  }

  .count {
    font-size: 13px;
    color: $text-secondary;

    b {
      color: $primary;
      font-size: 15px;
    }
  }
}

.list {
  min-height: 320px;
}

.col {
  margin-bottom: 16px;
}

.pager {
  margin-top: 26px;
  display: flex;
  justify-content: center;
}

@media (max-width: $bp-md) {

  .toolbar .count {
    display: none;
  }
}
</style>
