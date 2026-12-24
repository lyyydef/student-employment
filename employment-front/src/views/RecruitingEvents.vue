<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import ListPagination from '@/components/ListPagination.vue'
import { useLocalPagination } from '@/composables/useLocalPagination'
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Calendar, TopRight } from '@element-plus/icons-vue'
import RecruitingEventCards from '@/components/RecruitingEventCards.vue'
import RecruitingCalendarMonth from '@/components/RecruitingCalendarMonth.vue'
import { calendarPath, myEventsPath, recruitingEventsApi, type RecruitingEvent } from '@/api/recruitingEvent'
import { useUserStore } from '@/stores/user'

const props = defineProps<{ mine?: boolean }>()
const route = useRoute()
const user = useUserStore()
const mobile = computed(() => route.path.startsWith('/m/'))
const base = computed(() => calendarPath(mobile.value))
const data = ref<RecruitingEvent[]>([])
const page = ref(1)
const pageSize = ref(12)
const minePages = useLocalPagination(data)
const view = ref<'list' | 'month'>('list')
const total = ref(0)
const state = ref<'loading' | 'ready' | 'error'>('loading')
let request = 0

async function load() {
  const current = ++request
  state.value = 'loading'
  try {
    if (props.mine) {
      const result = await recruitingEventsApi.mine()
      if (current !== request) return
      data.value = result
    } else {
      const result = await recruitingEventsApi.upcoming(page.value, pageSize.value)
      if (current !== request) return
      data.value = result.list
      total.value = result.total
    }
    state.value = 'ready'
  } catch {
    if (current === request) state.value = 'error'
  }
}

watch([page, pageSize, view], () => {
  if (view.value === 'list') void load()
  else request++
}, { immediate: true })
</script>

<template>
  <div class="career-wrap event-page">
    <header class="calendar-head">
      <div>
        <span class="calendar-icon"><Calendar aria-hidden="true" /></span>
        <h1>{{ mine ? '我的活动' : '校招日历' }}</h1>
        <p>{{ mine ? '查看已报名的宣讲、交流和双选会。' : '提前安排下一场企业宣讲、线上交流或双选会。' }}</p>
      </div>
      <router-link v-if="mine || user.hasRole(['STUDENT'])" class="calendar-link"
                   :to="mine ? base : myEventsPath(mobile)">
        {{ mine ? '浏览校招活动' : '我的活动' }} <TopRight aria-hidden="true" />
      </router-link>
    </header>
    <el-radio-group v-if="!mine" v-model="view" class="view-picker" aria-label="活动展示方式">
      <el-radio-button value="list">近期活动</el-radio-button>
      <el-radio-button value="month">月视图</el-radio-button>
    </el-radio-group>
    <RecruitingCalendarMonth v-if="view === 'month'" :base="base" />
    <p v-else-if="state === 'loading'" class="calendar-empty" role="status">正在加载活动…</p>
    <div v-else-if="state === 'error'" class="calendar-empty" role="status">
      暂时无法加载活动 <button type="button" @click="load">重试</button>
    </div>
    <RecruitingEventCards v-else-if="data.length" :events="mine ? minePages.shown.value : data" :base="base" />
    <p v-else class="calendar-empty">{{ mine ? '你还没有报名任何活动。' : '近期暂无已公开的校招活动。' }}</p>
    <ListPagination v-if="!mine && view === 'list'" class="calendar-pages" aria-label="活动分页"
                    :current-page="page" :page-size="pageSize" :page-sizes="[12, 20, 30]" :total="total"
                    :disabled="state === 'loading'" @current-change="page = $event"
                    @size-change="page = 1; pageSize = $event" />
    <ListPagination v-else-if="mine" class="calendar-pages" aria-label="我的活动分页"
                    v-bind="minePages.props.value" :disabled="state === 'loading'"
                    @current-change="minePages.page.value = $event" @size-change="minePages.changeSize" />
  </div>
</template>

<style scoped>
.event-page { padding-block: clamp(20px, 4vw, 54px) 70px; color: var(--career-ink); }
.calendar-head {
  display: flex; align-items: end; justify-content: space-between; flex-wrap: wrap; gap: 20px;
  margin-bottom: 26px; padding: clamp(24px, 4.5vw, 60px); border-radius: 18px;
  background: linear-gradient(120deg, var(--career-night), #203651); color: white;
}
.calendar-icon { display: grid; place-items: center; width: 42px; height: 42px; border-radius: 11px; background: var(--career-highlight); color: var(--career-night); }
.calendar-icon svg { width: 22px; height: 22px; }
.calendar-head h1 { margin: 14px 0 6px; font-size: clamp(32px, 4.6vw, 62px); font-weight: 850; }
.calendar-head p { margin: 0; line-height: 1.6; color: var(--career-on-night-muted); }
.calendar-link { display: inline-flex; align-items: center; gap: 8px; color: var(--career-highlight); font-weight: 700; }
.calendar-link svg { width: 16px; height: 16px; }
.calendar-empty { padding: 36px 18px; border: 1px solid var(--career-line); border-radius: 14px; text-align: center; color: var(--career-muted); }
.calendar-empty button { color: var(--career-ink); border: 0; background: none; text-decoration: underline; cursor: pointer; }
.calendar-pages { display: flex; align-items: center; justify-content: center; gap: 12px; margin-top: 24px; }
.view-picker { margin-bottom: 16px; }
</style>
