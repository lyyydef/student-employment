<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { careerApi, type Preference } from '@/api/career'
import { jobTypes } from '@/api/job'
import { preferenceQuery, readJobFilters } from '@/utils/jobSearch'

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const emit = defineEmits<{ apply: [query: LocationQueryRaw] }>()
const values = ref<Preference>({})
const loading = ref(false)
const open = ref(false)
const mobile = computed(() => route.path.startsWith('/m/'))
const applied = computed(() => {
  const query = readJobFilters(route.query)
  return [query.city, query.jobType, query.industry, query.minSalary && query.minSalary + ' 元/月起'].filter(Boolean)
})
watch(() => route.fullPath, () => {
  values.value = readJobFilters(route.query)
}, { immediate: true })

function apply() {
  const filters = preferenceQuery(values.value)
  emit('apply', { ...route.query, ...filters, kw: route.query.kw })
  open.value = false
}

async function usePreference() {
  loading.value = true
  try {
    const query = preferenceQuery(await careerApi.preference())
    if (Object.values(query).some(Boolean)) {
      emit('apply', query)
      open.value = false
    } else {
      ElMessage.info('先设置期望职位、城市或薪资等筛选条件')
      void router.push({ path: mobile.value ? '/m/career' : '/student/career', query: { tab: 'preference' } })
    }
  } catch {
    // 请求层会提示失败原因。
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="job-filters">
    <div class="filter-actions">
      <el-button plain :aria-expanded="open" @click="open = !open">{{ open ? '收起筛选' : '更多筛选' }}</el-button>
      <el-button v-if="user.roleKey === 'STUDENT'" plain type="primary" :loading="loading" @click="usePreference">按求职意向筛选</el-button>
      <span v-if="applied.length">{{ applied.join(' · ') }}</span>
      <el-button v-if="applied.length" link @click="values = {}; apply()">清除条件</el-button>
    </div>
    <form v-if="open" class="filter-form" @submit.prevent="apply">
      <el-input v-model="values.city" aria-label="工作城市" placeholder="工作城市" maxlength="40" clearable />
      <el-select v-model="values.jobType" placeholder="工作性质" aria-label="工作性质" clearable>
        <el-option v-for="item in jobTypes" :key="item" :value="item" />
      </el-select>
      <el-input v-model="values.industry" aria-label="所属行业" placeholder="所属行业" maxlength="50" clearable />
      <el-input-number v-model="values.minSalary" :controls="false" :min="0" :max="1000000" :precision="0"
                       aria-label="最低月薪" placeholder="最低月薪（元）" />
      <el-button type="primary" native-type="submit">应用筛选</el-button>
      <small v-if="values.minSalary">按可识别的月薪下限筛选，面议和日薪岗位会被排除。</small>
    </form>
  </div>
</template>

<style scoped lang="scss">
.job-filters { margin-bottom: 16px; }
.filter-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
.filter-actions span, small { font-size: 13px; color: $text-secondary; overflow-wrap: anywhere; }
.filter-actions .el-button { margin: 0; }
.filter-form { @include card-pad(14px); margin-top: 10px; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)) auto; gap: 10px; }
.filter-form :deep(.el-input-number) { width: 100%; }
small { grid-column: 1 / -1; }
@media (max-width: 960px) { .filter-form { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
</style>
