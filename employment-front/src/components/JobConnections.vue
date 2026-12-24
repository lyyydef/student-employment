<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { ref, watch } from 'vue'
import { useUserStore } from '@/stores/user'
import { Star, StarFilled, OfficeBuilding, ArrowRight } from '@element-plus/icons-vue'
import { careerApi } from '@/api/career'
import type { JobVO } from '@/api/job'

const props = defineProps<{ job: JobVO; mobile?: boolean }>()
const user = useUserStore()
const saved = ref(false)
const busy = ref(false)
const unavailable = ref(false)

async function visit() {
  if (user.roleKey !== 'STUDENT') return
  const id = props.job.id
  busy.value = true
  unavailable.value = false
  try {
    const status = await careerApi.visit(id)
    if (id === props.job.id) saved.value = status
  } catch {
    if (id === props.job.id) unavailable.value = true
  } finally {
    if (id === props.job.id) busy.value = false
  }
}
watch(() => props.job.id, visit, { immediate: true })

async function toggle() {
  if (busy.value) return
  if (unavailable.value) return visit()
  const id = props.job.id
  busy.value = true
  try {
    if (saved.value) await careerApi.unfavorite(id)
    else await careerApi.favorite(id)
    if (id === props.job.id) saved.value = !saved.value
  } catch {
    // 由请求层显示错误，便于再次提交。
  } finally {
    if (id === props.job.id) busy.value = false
  }
}
</script>

<template>
  <div v-if="job.companyPublished || user.roleKey === 'STUDENT'" class="job-connections">
    <router-link v-if="job.companyPublished" :to="(mobile ? '/m' : '') + '/companies/' + job.companyId">
      <OfficeBuilding />企业主页<ArrowRight />
    </router-link>
    <template v-if="user.roleKey === 'STUDENT'">
      <router-link v-if="job.companyPublished" :to="{ path: mobile ? '/m/chat' : '/student/chat', query: {jobId: job.id} }">联系企业</router-link>
      <el-button plain round :icon="saved ? StarFilled : Star" :type="saved ? 'success' : 'primary'"
                 :loading="busy" :aria-pressed="saved" @click="toggle">
        {{ unavailable ? '重试读取收藏' : saved ? '取消收藏' : '收藏职位' }}
      </el-button>
      <router-link :to="mobile ? '/m/career' : '/student/career'">我的收藏</router-link>
    </template>
  </div>
</template>

<style scoped>
.job-connections { display: flex; align-items: center; flex-wrap: wrap; gap: 10px 16px; margin-block: 15px; }
a { display: inline-flex; align-items: center; gap: 4px; color: var(--career-highlight); font-weight: 600; font-size: 13px; min-height: 32px; }
a:hover { text-decoration: underline; }
svg { width: 15px; height: 15px; }
</style>
