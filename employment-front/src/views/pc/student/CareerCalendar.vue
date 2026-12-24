<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { scheduleApi, type ScheduleItem } from '@/api/hiring'
import { interviewsApi } from '@/api/interview'
import { formatDateTime } from '@/utils/format'

const router = useRouter()
const now = new Date()
const month = ref(new Date(now.getFullYear(), now.getMonth(), 1))
const day = ref<number>()
const items = ref<ScheduleItem[]>([])
const loading = ref(false)
const failed = ref(false)
const booking = ref(false)
const labels = { EVENT:'校招活动', INTERVIEW:'面试', OFFER:'Offer 截止' }
const weekdays = ['一','二','三','四','五','六','日']
const year = computed(() => month.value.getFullYear())
const number = computed(() => month.value.getMonth()+1)
const days = computed(() => new Date(year.value, number.value, 0).getDate())
const padding = computed(() => (month.value.getDay()+6)%7)
const currentMonth = computed(() => year.value === now.getFullYear() && number.value === now.getMonth()+1)
const itemsOn = (n:number) => items.value.filter(item => Number(item.time.slice(8,10)) === n)
const visible = computed(() => day.value ? itemsOn(day.value) : items.value)
const timestamp = (item:ScheduleItem) => Date.parse(item.time.replace(' ','T') + '+08:00')
const conflicts = computed(() => {
  const clashes = new Set<ScheduleItem>()
  const appointments = items.value.filter(i => i.kind !== 'OFFER')
  for (let i=0; i<appointments.length; i++) {
    const item = appointments[i]
    for (const other of appointments.slice(i+1)) {
      if (timestamp(other)-timestamp(item) >= 3600000) break
      if (item.interviewId && item.interviewId === other.interviewId) continue
      clashes.add(item)
      clashes.add(other)
    }
  }
  return clashes
})
let request = 0
async function load() {
  const id = ++request
  loading.value = true
  failed.value = false
  try {
    const rows = await scheduleApi.month(year.value, number.value)
    if (id === request) items.value = rows
  } catch {
    if (id === request) failed.value = true
  } finally { if (id === request) loading.value = false }
}
watch(month, () => {
  day.value = undefined
  items.value = []
  void load()
}, { immediate:true })

function move(offset:number) {
  month.value = new Date(year.value,number.value-1+offset,1)
}
function go(item:ScheduleItem) {
  if (item.kind === 'EVENT') void router.push('/events/' + item.targetId)
  else void router.push({path:'/student/applications', query:{status:item.kind === 'OFFER' ? 'OFFER_PENDING' : 'INTERVIEWING'}})
}
async function confirm(item: ScheduleItem) {
  if (booking.value || !item.interviewId) return
  booking.value = true
  try {
    const records = await interviewsApi.records(item.targetId)
    const record = records.find(r => r.id === item.interviewId)
    const multiple = !!record?.availableTimes?.length
    if (record?.status !== 'PENDING_CONFIRM' ||
      !(multiple ? record.availableTimes?.includes(item.time) : record.interviewTime === item.time)) {
      ElMessage.warning('面试时间已变化，日历已刷新')
      await load()
      return
    }
    const warning = conflicts.value.has(item) ? '与其他日程相距不足一小时。' : ''
    await ElMessageBox.confirm(warning + '确认参加 ' + formatDateTime(item.time) + ' 的面试吗？', item.title)
    await interviewsApi.confirm(item.interviewId, multiple ? item.time : undefined)
    ElMessage.success('已确认面试')
    await load()
  } catch { /* 取消或由请求层提示 */ }
  finally { booking.value = false }
}
</script>

<template>
  <section class="personal-calendar">
    <header><h2>求职日历</h2><el-button :loading="loading" @click="load">刷新</el-button></header>
    <div class="layout" v-loading="loading">
      <section class="month">
        <header>
          <el-button circle aria-label="上个月" @click="move(-1)">‹</el-button>
          <b>{{ year }} 年 {{ number }} 月</b>
          <el-button circle aria-label="下个月" @click="move(1)">›</el-button>
        </header>
        <div class="grid">
          <small v-for="label in weekdays" :key="label">{{ label }}</small>
          <span v-for="n in padding" :key="'blank'+n" />
          <button v-for="n in days" :key="n" :class="{today: currentMonth && now.getDate()===n, selected:day===n}"
                  :aria-label="n + ' 日，' + itemsOn(n).length + ' 项'" :aria-pressed="day===n"
                  @click="day = day===n ? undefined : n">
            {{ n }}
            <span><i v-for="kind in new Set(itemsOn(n).map(i => i.kind))" :key="kind" :class="kind" /></span>
          </button>
        </div>
        <div class="legend"><span v-for="(label,kind) in labels" :key="kind"><i :class="kind" />{{ label }}</span></div>
        <el-button link @click="month = new Date(now.getFullYear(), now.getMonth(), 1)">回到本月</el-button>
      </section>
      <section class="agenda">
        <header>
          <h3>{{ day ? number + ' 月 ' + day + ' 日' : '全月日程' }} · {{ visible.length }} 项</h3>
          <el-button v-if="day" link @click="day = undefined">查看全月</el-button>
        </header>
        <p class="hint">面试备选时间会逐项列出，确认后只保留选定时间。</p>
        <el-empty v-if="failed" description="日程加载失败，请刷新" />
        <el-empty v-else-if="!visible.length && !loading" description="暂无日程" />
        <article v-for="item in visible" :key="item.kind + '-' + item.targetId + item.time">
          <strong><i :class="item.kind" />{{ labels[item.kind] }} · {{ formatDateTime(item.time) }}</strong>
          <p>{{ item.title }}</p>
          <p v-if="item.location" class="hint">{{ item.location }}</p>
          <el-tag v-if="conflicts.has(item)" type="warning" size="small">与其他日程相距不足 1 小时</el-tag>
          <div class="actions">
            <el-button v-if="item.kind==='INTERVIEW' && item.pending" size="small" type="primary"
                       :disabled="booking || timestamp(item) <= Date.now()" @click="confirm(item)">预约此时间</el-button>
            <el-button link type="primary" @click="go(item)">{{ item.kind==='EVENT' ? '查看活动' : '查看投递' }}</el-button>
          </div>
        </article>
      </section>
    </div>
  </section>
</template>

<style scoped lang="scss">
.personal-calendar { padding-bottom: 64px; }
header { @include flex-between; margin-bottom: 16px; }
h2 { font-size: 20px; }
.layout { display: grid; grid-template-columns: minmax(310px, 44%) minmax(0,1fr); gap: 16px; align-items: start; }
.month, .agenda { @include card-pad(18px); }
.grid { display: grid; grid-template-columns: repeat(7,minmax(0,1fr)); gap: 3px; text-align: center; }
.grid button { min-height: 43px; border: 1px solid transparent; background: white; color: $ink; cursor: pointer; border-radius: 9px; font: inherit; }
.grid button:hover { background: $surface; }
.grid button.today { border-color: $accent; }
.grid button.selected { background: $highlight; font-weight: bold; }
.grid button span { display: flex; justify-content: center; align-items: center; gap: 3px; height: 10px; }
.legend { display: flex; flex-wrap: wrap; gap: 12px; padding: 14px 0; color: $text-secondary; font-size: 12px; }
i { display:inline-block; width: 6px; height: 6px; border-radius: 50%; }
.legend i, strong i { margin-right: 5px; vertical-align: middle; }
.EVENT { background: #466eb0; }
.OFFER { background: #c97916; }
.INTERVIEW { background: $accent; }
article { padding-block: 14px; border-top: 1px solid $border-light; line-height: 1.85; overflow-wrap: anywhere; }
.actions { margin-top: 6px; }
.hint, small { font-size: 12px; color: $text-muted; line-height: 1.7; }
@media (max-width: 980px) { .layout { grid-template-columns: minmax(0,1fr); } }
</style>
