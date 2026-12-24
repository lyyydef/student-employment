<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { Calendar, Location, TopRight } from '@element-plus/icons-vue'
import { eventKinds, type RecruitingEvent } from '@/api/recruitingEvent'

defineProps<{ events: RecruitingEvent[]; base: string }>()
</script>

<template>
  <ul class="event-grid">
    <li v-for="event in events" :key="event.id">
      <router-link :to="`${base}/${event.id}`" class="event-card">
        <div class="event-top">
          <time :datetime="event.startsAt + '+08:00'" class="event-date">
            <span>{{ Number(event.startsAt.slice(5, 7)) }} 月</span>
            <strong>{{ event.startsAt.slice(8, 10) }}</strong>
          </time>
          <span class="event-kind">{{ eventKinds[event.kind] }}</span>
        </div>
        <div class="event-name">
          <h3>{{ event.title }}</h3>
          <p>{{ event.companyName }}</p>
        </div>
        <div class="event-meta">
          <span><Calendar aria-hidden="true" />{{ event.startsAt.slice(11, 16) }}</span>
          <span><Location aria-hidden="true" />{{ event.location }}</span>
        </div>
        <div class="event-open">查看活动 <TopRight aria-hidden="true" /></div>
      </router-link>
    </li>
  </ul>
</template>

<style scoped>
.event-grid { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 16px; }
.event-grid > li { display: flex; min-width: 0; }
.event-card {
  display: flex; flex: 1; flex-direction: column; gap: 20px; min-width: 0;
  padding: clamp(19px, 2.2vw, 30px); border: 1px solid var(--career-line);
  border-radius: 16px; color: var(--career-ink); background: white;
  transition: border-color .2s, box-shadow .2s;
}
.event-card:hover, .event-card:focus-visible { border-color: var(--career-ink); box-shadow: 0 10px 24px #10233b12; }
.event-top, .event-open, .event-meta, .event-meta > span { display: flex; align-items: center; }
.event-top, .event-open { justify-content: space-between; gap: 10px; }
.event-date { display: grid; place-items: center; width: 66px; padding: 9px 0 10px; border-radius: 11px; color: var(--career-highlight); background: var(--career-night); }
.event-date span { font-size: 12px; font-weight: 700; }
.event-date strong { font-size: 32px; line-height: 1; font-variant-numeric: tabular-nums; }
.event-kind { align-self: start; background: var(--career-highlight); color: var(--career-night); border-radius: 40px; padding: 5px 10px; font-size: 12px; font-weight: 700; white-space: nowrap; }
.event-name { flex: 1; }
.event-name h3 { margin: 0 0 6px; font-size: clamp(19px, 1.9vw, 25px); font-weight: 800; overflow-wrap: anywhere; }
.event-name p { margin: 0; color: var(--career-muted); font-size: 14px; }
.event-meta { flex-wrap: wrap; gap: 7px 15px; color: var(--career-muted); font-size: 13px; }
.event-meta > span { min-width: 0; gap: 5px; overflow-wrap: anywhere; }
.event-meta svg, .event-open svg { flex: none; width: 16px; height: 16px; }
.event-open { border-top: 1px solid var(--career-line); padding-top: 14px; font-size: 14px; font-weight: 750; }
@media (max-width: 840px) { .event-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 590px) { .event-grid { grid-template-columns: 1fr; gap: 12px; } .event-card { gap: 14px; } }
@media (prefers-reduced-motion: reduce) { .event-card { transition: none; } }
</style>
