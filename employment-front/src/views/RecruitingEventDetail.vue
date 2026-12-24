<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowLeft, Calendar, Location, TopRight } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { calendarPath, eventKinds, eventStarted, myEventsPath, recruitingEventsApi, type EventParticipation, type RecruitingEvent } from '@/api/recruitingEvent'
import { useUserStore } from '@/stores/user'
import { formatDateTime } from '@/utils/format'

const route = useRoute()
const user = useUserStore()
const mobile = computed(() => route.path.startsWith('/m/'))
const event = ref<RecruitingEvent>()
const state = ref<'loading' | 'ready' | 'missing' | 'error'>('loading')
const participation = ref<EventParticipation>()
const registered = computed(() => participation.value?.registered ?? null)
const saving = ref(false)
const checkingIn = ref(false)
const revision = ref(0)
const currentTime = ref(Date.now())
const started = computed(() => event.value ? Date.parse(event.value.startsAt + '+08:00') <= currentTime.value : false)
const checkInOpen = computed(() => {
  const status = participation.value
  if (!status?.opensAt || !status.closesAt || status.checkedInAt) return false
  return currentTime.value >= Date.parse(status.opensAt + '+08:00') &&
    currentTime.value < Date.parse(status.closesAt + '+08:00')
})
let clock: ReturnType<typeof setInterval>
onMounted(() => { clock = setInterval(() => { currentTime.value = Date.now() }, 10000) })
onBeforeUnmount(() => clearInterval(clock))

watch([() => route.params.id, () => user.hasRole(['STUDENT']), revision], async ([id, isStudent], _, onCleanup) => {
  const request = new AbortController()
  onCleanup(() => request.abort())
  state.value = 'loading'
  event.value = undefined
  participation.value = undefined
  try {
    const result = await recruitingEventsApi.detail(String(id), request.signal)
    if (request.signal.aborted) return
    event.value = result
    state.value = 'ready'
  } catch (error) {
    if (request.signal.aborted) return
    state.value = Number((error as { code?: number }).code) === 404 ? 'missing' : 'error'
    return
  }
  if (isStudent) {
    try {
      const value = await recruitingEventsApi.participation(String(id), request.signal)
      if (!request.signal.aborted) participation.value = value
    } catch {
      if (!request.signal.aborted) participation.value = undefined
    }
  }
}, { immediate: true })

async function changeRegistration() {
  const current = event.value
  if (!current || saving.value || checkingIn.value || registered.value === null || eventStarted(current)) return
  const cancel = registered.value
  saving.value = true
  try {
    if (cancel) {
      try {
        await ElMessageBox.confirm('取消后可在活动开始前重新报名。', '取消报名', {
          confirmButtonText: '确认取消', cancelButtonText: '保留报名',
        })
      } catch {
        return
      }
      await recruitingEventsApi.cancel(current.id)
    } else {
      await recruitingEventsApi.register(current.id)
    }
    if (event.value?.id === current.id) revision.value++
    ElMessage.success(cancel ? '已取消报名' : '报名成功')
  } catch {
    if (event.value?.id === current.id) revision.value++
  } finally {
    saving.value = false
  }
}

async function checkIn() {
  const current = event.value
  if (!current || !checkInOpen.value || checkingIn.value || saving.value) return
  checkingIn.value = true
  try {
    const status = await recruitingEventsApi.checkIn(current.id)
    if (event.value?.id === current.id) participation.value = status
    ElMessage.success('签到成功')
  } catch {
    if (event.value?.id === current.id) revision.value++
  } finally {
    checkingIn.value = false
  }
}
</script>

<template>
  <div class="career-wrap event-detail">
    <router-link class="back" :to="calendarPath(mobile)"><ArrowLeft aria-hidden="true" /> 校招日历</router-link>
    <p v-if="state === 'loading'" role="status">正在加载活动…</p>
    <p v-else-if="state === 'missing'" role="status">该活动尚未公开或已不可访问。</p>
    <div v-else-if="state === 'error'" role="status">暂时无法加载活动 <el-button link @click="revision++">重试</el-button></div>
    <template v-if="event">
      <header class="detail-hero">
        <span class="kind">{{ eventKinds[event.kind] }}</span>
        <h1>{{ event.title }}</h1>
        <p>{{ event.companyName }}</p>
      </header>
      <div class="detail-grid">
        <article class="detail-panel">
          <h2>活动介绍</h2>
          <p class="description">{{ event.description }}</p>
          <router-link v-if="event.jobId" class="job-link"
                       :to="`${mobile ? '/m/jobs' : '/jobs'}/${event.jobId}`">
            相关职位 · {{ event.jobTitle }} <TopRight aria-hidden="true" />
          </router-link>
        </article>
        <aside class="detail-panel details">
          <h2>时间与地点</h2>
          <p><Calendar aria-hidden="true" /><time :datetime="event.startsAt + '+08:00'">{{ formatDateTime(event.startsAt) }}（北京时间）</time></p>
          <p><Location aria-hidden="true" /> <span>{{ event.location }}</span></p>
          <hr />
          <p v-if="started">{{ registered ? '已报名 · 活动已开始' : '活动已开始，报名已截止' }}</p>
          <router-link v-if="!user.isLoggedIn" class="cta" :to="{ path: mobile ? '/m/login' : '/login', query: { redirect: route.fullPath } }">
            {{ started ? '登录查看报名和签到' : '登录后报名' }} <TopRight aria-hidden="true" />
          </router-link>
          <template v-else-if="!started && user.hasRole(['STUDENT'])">
            <template v-if="registered !== null">
              <p v-if="registered" role="status">已报名</p>
              <el-button v-if="!participation?.checkedInAt" class="signup" :type="registered ? 'default' : 'primary'"
                         :loading="saving" :disabled="checkingIn" @click="changeRegistration">
                {{ registered ? '取消报名' : '报名参加' }}
              </el-button>
            </template>
            <el-button v-else link @click="revision++">刷新报名状态</el-button>
          </template>
          <template v-if="registered && participation">
            <p v-if="participation.checkedInAt" role="status">已签到 · {{ formatDateTime(participation.checkedInAt) }}</p>
            <el-button v-else-if="checkInOpen" class="signup" type="primary" :loading="checkingIn" :disabled="saving" @click="checkIn">
              签到
            </el-button>
            <p v-else>签到开放时间 {{ formatDateTime(participation.opensAt) }} 至 {{ formatDateTime(participation.closesAt) }}（北京时间）</p>
          </template>
          <router-link v-if="registered" class="job-link" :to="myEventsPath(mobile)">查看我的活动 <TopRight aria-hidden="true" /></router-link>
        </aside>
      </div>
    </template>
  </div>
</template>

<style scoped>
.event-detail { padding-block: clamp(20px, 3vw, 40px) 76px; color: var(--career-ink); }
.back, .job-link, .cta { display: inline-flex; align-items: center; gap: 7px; font-weight: 750; }
.back { margin-bottom: 18px; }
.back svg, .job-link svg, .cta svg, .details svg { flex: none; width: 17px; height: 17px; }
.detail-hero { padding: clamp(26px, 5vw, 64px); border-radius: 18px; background: linear-gradient(120deg, var(--career-night), #203651); color: white; }
.kind { display: inline-block; padding: 5px 11px; border-radius: 30px; color: var(--career-night); background: var(--career-highlight); font-size: 13px; font-weight: 750; }
.detail-hero h1 { margin: 16px 0 10px; font-size: clamp(29px, 4.7vw, 58px); line-height: 1.15; font-weight: 850; overflow-wrap: anywhere; }
.detail-hero p { margin: 0; color: var(--career-on-night-muted); }
.detail-grid { display: grid; grid-template-columns: minmax(0, 1.7fr) minmax(0, 1fr); align-items: start; gap: 18px; margin-top: 18px; }
.detail-panel { border-radius: 14px; padding: clamp(20px, 3vw, 38px); border: 1px solid var(--career-line); background: white; }
.detail-panel h2 { margin: 0 0 14px; font-size: 21px; font-weight: 800; }
.description { margin: 0 0 20px; white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.75; }
.details p { display: flex; gap: 8px; align-items: baseline; overflow-wrap: anywhere; color: var(--career-muted); }
.details hr { border: 0; border-top: 1px solid var(--career-line); margin: 20px 0; }
.job-link { margin-top: 14px; }
.signup, .cta { min-height: 44px; width: 100%; }
.details .signup + .signup { margin: 8px 0 0; }
.cta { justify-content: center; background: var(--career-highlight); color: var(--career-night); border-radius: 9px; }
@media (max-width: 710px) { .detail-grid { grid-template-columns: 1fr; } }
</style>
