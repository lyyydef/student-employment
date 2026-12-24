<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ArrowLeft, ArrowRight } from '@element-plus/icons-vue'
import { eventKinds, recruitingEventsApi, type CalendarEvent } from '@/api/recruitingEvent'

defineProps<{ base: string }>()

const current = new Date(Date.now() + 8 * 3600000)
const today = current.toISOString().slice(0, 10)
const month = ref(new Date(Date.UTC(current.getUTCFullYear(), current.getUTCMonth(), 1)))
const selected = ref(today)
const events = ref<CalendarEvent[]>([])
const state = ref<'loading' | 'ready' | 'error'>('loading')
const reload = ref(0)
const weekdays = ['一', '二', '三', '四', '五', '六', '日']
const year = computed(() => month.value.getUTCFullYear())
const monthNumber = computed(() => month.value.getUTCMonth() + 1)
const startPadding = computed(() => (month.value.getUTCDay() + 6) % 7)
const days = computed(() => new Date(Date.UTC(year.value, monthNumber.value, 0)).getUTCDate())
const monthPrefix = computed(() => month.value.toISOString().slice(0, 7))
const dayKey = (day: number) => monthPrefix.value + '-' + String(day).padStart(2, '0')

const eventsByDay = computed(() => {
  const grouped = new Map<string, CalendarEvent[]>()
  for (const event of events.value) {
    const day = event.startsAt.slice(0, 10)
    const list = grouped.get(day) ?? []
    list.push(event)
    grouped.set(day, list)
  }
  return grouped
})
const selectedEvents = computed(() => eventsByDay.value.get(selected.value) ?? [])

function changeMonth(step: number) {
  month.value = new Date(Date.UTC(year.value, monthNumber.value - 1 + step, 1))
  selected.value = monthPrefix.value === today.slice(0, 7) ? today : dayKey(1)
}

watch([month, reload], async (_, __, onCleanup) => {
  const request = new AbortController()
  onCleanup(() => request.abort())
  state.value = 'loading'
  events.value = []
  try {
    const result = await recruitingEventsApi.month(year.value, monthNumber.value, request.signal)
    if (!request.signal.aborted) {
      events.value = result
      if (!eventsByDay.value.has(selected.value) && events.value.length) {
        selected.value = events.value[0].startsAt.slice(0, 10)
      }
      state.value = 'ready'
    }
  } catch {
    if (!request.signal.aborted) state.value = 'error'
  }
}, { immediate: true })
</script>

<template>
  <section class="month-calendar" aria-label="校招日历月视图">
    <div class="month-navigation">
      <el-button :icon="ArrowLeft" aria-label="上个月" @click="changeMonth(-1)" />
      <h2 aria-live="polite">{{ year }} 年 {{ monthNumber }} 月</h2>
      <el-button :icon="ArrowRight" aria-label="下个月" @click="changeMonth(1)" />
    </div>
    <div class="month-grid">
      <span v-for="weekday in weekdays" :key="weekday" class="weekday">周{{ weekday }}</span>
      <span v-for="blank in startPadding" :key="'blank-' + blank" aria-hidden="true" />
      <button v-for="day in days" :key="day" type="button" class="day"
              :aria-pressed="selected === dayKey(day)" :aria-current="today === dayKey(day) ? 'date' : undefined"
              :aria-label="dayKey(day) + '，' + (eventsByDay.get(dayKey(day))?.length ?? 0) + ' 场活动'"
              @click="selected = dayKey(day)">
        {{ day }}
        <span v-if="eventsByDay.has(dayKey(day))" class="day-count">{{ eventsByDay.get(dayKey(day))?.length }}</span>
      </button>
    </div>
    <h3>{{ selected }} 活动</h3>
    <p v-if="state === 'loading'" role="status">正在加载月历活动…</p>
    <p v-else-if="state === 'error'" role="status">
      月历暂时无法加载 <el-button link @click="reload++">重试</el-button>
    </p>
    <ul v-else-if="selectedEvents.length">
      <li v-for="event in selectedEvents" :key="event.id">
        <router-link :to="base + '/' + event.id">
          <time :datetime="event.startsAt + '+08:00'">{{ event.startsAt.slice(11, 16) }}</time>
          <strong>{{ event.title }}</strong>
          <span>{{ eventKinds[event.kind] }}</span>
        </router-link>
      </li>
    </ul>
    <p v-else>当天暂无活动。</p>
  </section>
</template>

<style scoped>
.month-calendar { padding: clamp(14px, 3vw, 30px); border: 1px solid var(--career-line); border-radius: 16px; background: white; }
.month-navigation { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 12px; }
.month-navigation h2 { margin: 0; font-size: clamp(19px, 4vw, 25px); }
.month-grid { display: grid; grid-template-columns: repeat(7, minmax(0, 1fr)); gap: 4px; }
.weekday { text-align: center; color: var(--career-muted); font-size: 12px; padding-block: 7px; }
.day { min-width: 0; min-height: 43px; display: grid; place-items: center; gap: 3px; padding: 5px 0; border-radius: 7px; cursor: pointer; font: inherit; color: var(--career-ink); background: var(--career-paper); border: 1px solid transparent; }
.day[aria-current] { border-color: var(--career-muted); }
.day[aria-pressed='true'] { background: var(--career-night); color: white; }
.day-count { border-radius: 9px; padding: 0 5px; font-size: 11px; background: var(--career-highlight); color: var(--career-night); }
.month-calendar h3 { margin: 22px 0 8px; }
.month-calendar ul { padding: 0; margin: 0; list-style: none; }
.month-calendar li a { display: flex; align-items: baseline; flex-wrap: wrap; gap: 8px 14px; padding: 10px 0; border-top: 1px solid var(--career-line); }
.month-calendar li a span, .month-calendar p { color: var(--career-muted); }
</style>
