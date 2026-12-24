<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { careerApi, type MarkedJob, type Preference } from '@/api/career'
import { jobTypes } from '@/api/job'
import { preferenceQuery } from '@/utils/jobSearch'
import { formatDate } from '@/utils/format'
import JobCard from '@/components/JobCard.vue'
import ListPagination from '@/components/ListPagination.vue'

const route = useRoute()
const router = useRouter()
const section = computed(() => route.query.tab === 'history' || route.query.tab === 'preference' ? route.query.tab : 'favorites')
const jobsPath = computed(() => route.path.startsWith('/m/') ? '/m/jobs' : '/student/jobs')
const page = ref(1)
const size = ref(10)
const total = ref(0)
const entries = ref<MarkedJob[]>([])
const preference = ref<Preference>({})
const busy = ref(false)
const failed = ref(false)
const loading = ref(false)
let sequence = 0

async function load() {
  const current = ++sequence
  loading.value = true
  failed.value = false
  try {
    if (section.value === 'preference') {
      const data = await careerApi.preference()
      if (current === sequence) preference.value = data
      return
    }
    const data = await careerApi.list(section.value === 'favorites' ? 'FAVORITES' : 'HISTORY', page.value, size.value)
    if (current !== sequence) return
    if (!data.list.length && page.value > 1) {
      page.value = Math.max(1, Math.min(page.value - 1, Math.ceil(data.total / size.value)))
      await load()
      return
    }
    entries.value = data.list
    total.value = data.total
  } catch {
    if (current === sequence) failed.value = true
  } finally {
    if (current === sequence) loading.value = false
  }
}
watch(section, () => {
  page.value = 1
  entries.value = []
  total.value = 0
  void load()
}, { immediate: true })

async function update(action: () => Promise<unknown>, message: string) {
  if (busy.value || loading.value) return
  busy.value = true
  try {
    await action()
    ElMessage.success(message)
    await load()
  } catch {
    // 请求层提供提示，保留原有内容。
  } finally {
    busy.value = false
  }
}

async function clearHistory() {
  try {
    await ElMessageBox.confirm('将清空本账号的全部浏览历史，已收藏的职位会保留。', '清空浏览历史',
      { confirmButtonText: '确认清空', cancelButtonText: '取消', type: 'warning' })
  } catch { return }
  await update(careerApi.clearHistory, '浏览历史已清空')
}

function switchTab(name: string | number) {
  void router.replace({ path: route.path, query: name === 'favorites' ? {} : { tab: String(name) } })
}
</script>

<template>
  <div class="career-page">
    <div class="career-head">
      <h2>求职管理</h2>
      <el-button plain @click="router.push(jobsPath)">浏览职位</el-button>
    </div>
    <el-tabs :model-value="section" @tab-change="switchTab">
      <el-tab-pane label="我的收藏" name="favorites" :disabled="busy" />
      <el-tab-pane label="浏览历史" name="history" :disabled="busy" />
      <el-tab-pane label="求职意向" name="preference" :disabled="busy" />
    </el-tabs>
    <section v-loading="loading" class="career-content">
      <el-empty v-if="failed" description="加载失败"><el-button @click="load">重试</el-button></el-empty>
      <el-form v-else-if="section === 'preference' && !loading" label-position="top" class="preference" :disabled="busy"
               @submit.prevent="update(() => careerApi.save(preference), '求职意向已保存')">
        <el-form-item label="期望职位"><el-input v-model="preference.positionName" placeholder="如：Java 开发" maxlength="60" clearable /></el-form-item>
        <el-form-item label="期望城市"><el-input v-model="preference.city" placeholder="如：上海" maxlength="40" clearable /></el-form-item>
        <el-form-item label="期望行业"><el-input v-model="preference.industry" placeholder="如：互联网" maxlength="50" clearable /></el-form-item>
        <el-form-item label="工作性质">
          <el-select v-model="preference.jobType" clearable placeholder="不限">
            <el-option v-for="item in jobTypes" :key="item" :value="item" />
          </el-select>
        </el-form-item>
        <el-form-item label="最低月薪（元）">
          <el-input-number v-model="preference.minSalary" :min="0" :max="1000000" :precision="0" :controls="false" placeholder="不限" />
        </el-form-item>
        <el-form-item label="可到岗日期">
          <el-date-picker v-model="preference.availableFrom" type="date" value-format="YYYY-MM-DD" placeholder="待定" />
        </el-form-item>
        <p>保存后可在职位大厅按意向筛选。到岗日期仅供个人记录。</p>
        <div class="pref-actions">
          <el-button type="primary" native-type="submit" :loading="busy">保存意向</el-button>
          <el-button @click="router.push({ path: jobsPath, query: preferenceQuery(preference) })">查看符合意向的职位</el-button>
        </div>
      </el-form>
      <template v-else-if="section !== 'preference'">
        <div class="career-head">
          <span>共 {{ total }} 个职位</span>
          <el-button v-if="section === 'history' && total" link type="danger" :disabled="busy" @click="clearHistory">清空浏览历史</el-button>
        </div>
        <div class="marked-jobs">
          <article v-for="entry in entries" :key="entry.jobId" class="entry">
            <JobCard v-if="entry.job" :job="entry.job" :search-to="jobsPath" :link-to="jobsPath + '/' + entry.jobId" />
            <div v-else class="unavailable">
              <b>{{ entry.title }}</b><p>{{ entry.companyName }}</p>
              <el-tag type="info">暂不可投递</el-tag>
            </div>
            <footer>
              <time>{{ formatDate(entry.markedAt, true) }}</time>
              <el-button v-if="entry.saved" link :disabled="busy" @click="update(() => careerApi.unfavorite(entry.jobId), '已取消收藏')">取消收藏</el-button>
              <el-button v-else-if="entry.job" link type="primary" :disabled="busy" @click="update(() => careerApi.favorite(entry.jobId), '已收藏')">收藏职位</el-button>
              <el-button v-if="section === 'history'" link :disabled="busy" @click="update(() => careerApi.forget(entry.jobId), '已移除记录')">移除记录</el-button>
            </footer>
          </article>
        </div>
        <el-empty v-if="!entries.length && !loading" :description="section === 'history' ? '还没有浏览过职位' : '还没有收藏职位，打开职位详情即可收藏'" />
        <ListPagination v-if="total" :current-page="page" :page-size="size" :total="total" :disabled="loading || busy"
                        @current-change="page = $event; load()" @size-change="size = $event; page = 1; load()" />
      </template>
    </section>
  </div>
</template>

<style scoped lang="scss">
.career-page { max-width: 1160px; margin: auto; padding-bottom: 72px; }
.career-head { @include flex-between; margin-bottom: 14px; color: $text-secondary; }
.career-head h2 { color: $ink; font-size: 20px; }
.career-content { min-height: 240px; }
.marked-jobs { display: grid; gap: 16px; grid-template-columns: repeat(auto-fill, minmax(min(100%, 330px), 1fr)); margin-bottom: 22px; }
.entry { display: grid; grid-template-rows: 1fr auto; min-width: 0; }
.entry footer { display: flex; flex-wrap: wrap; align-items: center; padding: 9px 4px; gap: 8px; }
.entry .el-button { margin: 0; font-size: 13px; }
time { margin-right: auto; font-size: 12px; color: $text-muted; }
.unavailable { @include card-pad(18px); color: $text-muted; line-height: 2; overflow-wrap: anywhere; }
.preference {
  @include card-pad(22px);
  display: grid; column-gap: 20px; max-width: 780px; grid-template-columns: 1fr 1fr;
  :deep(.el-input-number), :deep(.el-date-editor) { width: 100%; min-width: 0; }
  p { grid-column: 1 / -1; color: $text-muted; font-size: 13px; line-height: 1.65; }
  .pref-actions { grid-column: 1 / -1; margin-top: 18px; display: flex; flex-wrap: wrap; gap: 10px; }
  .el-button { margin: 0; }
}
@media (max-width: 640px) { .preference { grid-template-columns: minmax(0,1fr); padding: 16px; } }
</style>
