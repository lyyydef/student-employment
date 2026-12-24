<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { companyApi, type CompanyProfile } from '@/api/company'
import { jobsApi, type JobVO } from '@/api/job'
import JobCard from '@/components/JobCard.vue'
import ListPagination from '@/components/ListPagination.vue'

const route = useRoute()
const router = useRouter()
const company = ref<CompanyProfile | null>(null)
const jobs = ref<JobVO[]>([])
const loading = ref(false)
const failed = ref(false)
const page = ref(1)
const size = ref(12)
const total = ref(0)
const jobBase = computed(() => route.path.startsWith('/m/') ? '/m/jobs' : '/jobs')
let sequence = 0

async function load() {
  const companyId = Number(route.params.id)
  const current = ++sequence
  loading.value = true
  failed.value = false
  try {
    const [profile, result] = await Promise.all([
      companyApi.profile(companyId),
      jobsApi.list({ companyId, pageNum: page.value, pageSize: size.value, sortField: 'id', sortOrder: 'desc' }),
    ])
    if (current !== sequence) return
    company.value = profile
    jobs.value = result.list
    total.value = result.total
  } catch {
    if (current === sequence) failed.value = true
  } finally {
    if (current === sequence) loading.value = false
  }
}

watch(() => route.params.id, () => {
  company.value = null
  page.value = 1
  void load()
}, { immediate: true })
</script>

<template>
  <main v-loading="loading" class="career-wrap company-page">
    <el-button link @click="router.options.history.state.back ? router.back() : router.push(jobBase)">← 返回</el-button>
    <el-empty v-if="failed" description="企业主页暂时无法访问"><el-button @click="load">重试</el-button></el-empty>
    <template v-else-if="company">
      <header class="company-heading">
        <div class="initial">{{ company.companyName.slice(0, 1) }}</div>
        <div>
          <h1>{{ company.companyName }}</h1>
          <p>{{ company.industry ? company.industry + ' · ' : '' }}已通过企业资质审核</p>
        </div>
      </header>
      <div v-if="company.introduction || company.workplace || company.perks" class="profile-copy">
        <section v-if="company.introduction"><h2>企业介绍</h2><p>{{ company.introduction }}</p></section>
        <section v-if="company.workplace"><h2>工作环境</h2><p>{{ company.workplace }}</p></section>
        <section v-if="company.perks"><h2>福利待遇</h2><p>{{ company.perks }}</p></section>
      </div>
      <h2>在招职位（{{ total }}）</h2>
      <div class="company-jobs">
        <JobCard v-for="job in jobs" :key="job.id" :job="job" :link-to="jobBase + '/' + job.id" :search-to="jobBase" />
      </div>
      <el-empty v-if="!jobs.length && !loading" description="暂时没有在招职位" />
      <ListPagination v-if="total" :current-page="page" :page-size="size" :page-sizes="[12, 24, 48]"
                      :total="total" :disabled="loading" @current-change="page = $event; load()"
                      @size-change="size = $event; page = 1; load()" />
    </template>
  </main>
</template>

<style scoped lang="scss">
.company-page { padding-block: 22px 70px; min-height: 50vh; overflow-wrap: anywhere; }
.company-heading {
  display: flex; align-items: center; gap: 20px; padding: clamp(20px, 4vw, 48px);
  margin: 18px 0 24px; border-radius: $radius-lg; color: white;
  background: linear-gradient(90deg, $night, #132745cc), url('@/assets/campus-ascent.webp') right 61% / cover;
  h1 { font-size: clamp(21px, 3vw, 36px); }
  p { color: $highlight; margin-top: 8px; font-size: 13px; }
}
.initial { flex: none; display: grid; place-items: center; background: $highlight; color: $night;
  width: 54px; height: 54px; border-radius: $radius; font-weight: 750; font-size: 23px; }
.profile-copy { @include card-pad(22px); margin-bottom: 26px; }
.profile-copy p { white-space: pre-wrap; line-height: 1.85; color: $text-secondary; margin-top: 8px; }
section + section { margin-top: 20px; }
h2 { font-size: 18px; }
.company-jobs { display: grid; gap: 16px; grid-template-columns: repeat(auto-fill, minmax(min(100%, 330px), 1fr)); margin: 16px 0 24px; }
</style>
