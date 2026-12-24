<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script lang="ts">
let playedEntrance = false
</script>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Bell, Briefcase, Document, Tickets, TopRight } from '@element-plus/icons-vue'
import CampusBrand from '@/components/CampusBrand.vue'
import JobCard from '@/components/JobCard.vue'
import JobSearchBox from '@/components/JobSearchBox.vue'
import RecruitingEventCards from '@/components/RecruitingEventCards.vue'
import { jobsApi, type JobSuggestion, type JobTag, type JobVO } from '@/api/job'
import { jobTagQuery } from '@/utils/jobSearch'
import { announcementsApi, type AnnouncementVO } from '@/api/announcement'
import { calendarPath, recruitingEventsApi, type RecruitingEvent } from '@/api/recruitingEvent'
import { useUserStore } from '@/stores/user'
import { HOME_BY_ROLE, MOBILE_HOME_BY_ROLE } from '@/constants'
import { formatDate } from '@/utils/format'
import heroImage from '@/assets/campus-ascent.webp'

const props = defineProps<{ mobile?: boolean }>()
const router = useRouter()
const user = useUserStore()
const isStudent = computed(() => user.hasRole(['STUDENT']))
const animateEntrance = !playedEntrance
playedEntrance = true

const jobsPath = computed(() => props.mobile ? '/m/jobs' : '/jobs')
const eventsPath = computed(() => calendarPath(!!props.mobile))
const loginPath = computed(() => props.mobile ? '/m/login' : '/login')
const dashboard = computed(() => user.roleKey
  ? (props.mobile ? MOBILE_HOME_BY_ROLE : HOME_BY_ROLE)[user.roleKey]
  : loginPath.value)
const studentDestination = computed(() => isStudent.value
  ? props.mobile ? '/m/resume' : '/student/resume'
  : user.isLoggedIn ? dashboard.value : { path: loginPath.value, query: { mode: 'register', role: 'student' } })
const recruitPath = computed(() => props.mobile ? '/m/recruit' : '/recruit')

const keyword = ref('')
const quickSearches: JobTag[] = [
  { label: 'Java', value: 'java', type: 'SKILL' },
  { label: '前端开发', value: 'frontend', type: 'ROLE' },
  { label: '数据分析', value: 'data', type: 'ROLE' },
  { label: '产品经理', value: 'product', type: 'ROLE' },
]
const jobs = ref<JobVO[]>([])
const jobStatus = ref<'loading' | 'ready' | 'error'>('loading')
const total = ref(0)
const companyCount = ref(0)
const partialCompanyCount = ref(false)
const notices = ref<AnnouncementVO[]>([])
const events = ref<RecruitingEvent[]>([])
const eventStatus = ref<'loading' | 'ready' | 'error'>('loading')
const noticeStatus = ref<'loading' | 'ready' | 'error'>('loading')
const activeNotice = ref<AnnouncementVO | null>(null)
const noticeVisible = ref(false)

function jobsLink(search: string) {
  const kw = search.trim()
  return { path: jobsPath.value, query: kw ? { kw } : {} }
}

function selectSuggestion(suggestion: JobSuggestion) {
  if (suggestion.type === 'JOB') {
    void router.push(jobsPath.value + '/' + suggestion.jobId)
  } else {
    void router.push({ path: jobsPath.value, query: jobTagQuery(suggestion) })
  }
}

async function loadJobs() {
  jobStatus.value = 'loading'
  try {
    const recent = await jobsApi.list({ pageNum: 1, pageSize: 100, sortField: 'createTime', sortOrder: 'desc' })
    jobs.value = recent.list.slice(0, props.mobile ? 4 : 6)
    total.value = recent.total
    companyCount.value = new Set(recent.list.map((job) => job.companyName).filter(Boolean)).size
    partialCompanyCount.value = recent.total > recent.list.length
    jobStatus.value = 'ready'
  } catch {
    jobStatus.value = 'error'
  }
}

async function loadNotices() {
  try {
    const recent = await announcementsApi.list({ pageNum: 1, pageSize: props.mobile ? 3 : 5 })
    notices.value = recent.list
    noticeStatus.value = 'ready'
  } catch {
    noticeStatus.value = 'error'
  }
}

async function loadEvents() {
  eventStatus.value = 'loading'
  try {
    events.value = (await recruitingEventsApi.upcoming(1, 3)).list
    eventStatus.value = 'ready'
  } catch {
    eventStatus.value = 'error'
  }
}

function openNotice(notice: AnnouncementVO) {
  activeNotice.value = notice
  noticeVisible.value = true
}

onMounted(() => {
  void loadJobs()
  void loadEvents()
  void loadNotices()
})
</script>

<template>
  <div class="career-landing" :class="{ 'animate-entrance': animateEntrance }">
    <section class="landing-hero" aria-labelledby="landing-title">
      <div class="hero-art" aria-hidden="true">
        <img class="hero-photo" :src="heroImage" alt="" fetchpriority="high" width="1536" height="1024" />
        <div class="hero-shade" />
      </div>
      <div v-if="mobile" class="career-wrap mobile-head">
        <CampusBrand compact to="/m/home" />
        <router-link :to="user.isLoggedIn ? dashboard : loginPath">
          {{ user.isLoggedIn ? '我的' : '登录' }} <TopRight aria-hidden="true" />
        </router-link>
      </div>

      <div class="career-wrap hero-content">
        <p class="eyebrow"><span /> 面向大学生的实习与校招</p>
        <h1 id="landing-title">
          <span class="headline-line"><span>从校园，</span></span>
          <span class="headline-line"><strong>向更远。</strong></span>
        </h1>
        <p class="hero-summary">发现值得投递的职位，从第一份简历到收到 Offer，每一步都看得见。</p>
        <div class="hero-actions">
          <router-link class="career-button" :to="jobsPath">探索职位 <TopRight aria-hidden="true" /></router-link>
          <router-link class="hero-secondary" :to="isStudent ? eventsPath : recruitPath">
            {{ isStudent ? '校招日历' : '企业招聘' }} <TopRight aria-hidden="true" />
          </router-link>
        </div>

        <div class="hero-search">
          <JobSearchBox v-model="keyword" @search="router.push(jobsLink($event))" @select="selectSuggestion" />
          <div class="search-links" aria-label="快捷搜索">
            <router-link v-for="tag in quickSearches" :key="tag.value" :to="{ path: jobsPath, query: jobTagQuery(tag) }">
              {{ tag.label }}
            </router-link>
          </div>
        </div>
      </div>
    </section>

    <div class="career-wrap landing-sections">
      <nav v-if="mobile" class="mobile-shortcuts" aria-label="求职快捷入口">
        <router-link to="/m/resume"><Document aria-hidden="true" /> 我的简历 <TopRight aria-hidden="true" /></router-link>
        <router-link to="/m/profile"><Tickets aria-hidden="true" /> 我的投递 <TopRight aria-hidden="true" /></router-link>
      </nav>

      <section class="latest" aria-labelledby="latest-title">
        <div class="section-head">
          <div>
            <h2 id="latest-title">最新职位</h2>
            <p v-if="jobStatus === 'ready'">
              <strong>{{ total.toLocaleString('zh-CN') }}</strong> 个在招职位
              <span v-if="companyCount" :title="partialCompanyCount ? '按最新 100 条职位统计' : undefined">
                <i aria-hidden="true" /> {{ partialCompanyCount ? '至少 ' : '' }}{{ companyCount }} 家企业正在招聘
              </span>
            </p>
          </div>
          <router-link class="section-link" :to="jobsPath">查看全部 <TopRight aria-hidden="true" /></router-link>
        </div>
        <div v-if="jobs.length" class="job-grid">
          <JobCard v-for="(job, index) in jobs" :key="job.id" :job="job" :link-to="jobsPath + '/' + job.id"
                   :search-to="jobsPath" :style="{ '--card-step': index }" />
        </div>
        <div v-else class="section-state" role="status">
          <template v-if="jobStatus === 'loading'">正在加载职位…</template>
          <template v-else-if="jobStatus === 'error'">
            职位暂时无法加载 <button type="button" @click="loadJobs">重试</button>
          </template>
          <template v-else>暂无在招职位</template>
        </div>
      </section>

      <section class="calendar-section" aria-labelledby="calendar-title">
        <div class="section-head">
          <div>
            <h2 id="calendar-title">校招日历</h2>
            <p>查看近期企业宣讲、线上交流和双选会</p>
          </div>
          <router-link class="section-link" :to="eventsPath">全部活动 <TopRight aria-hidden="true" /></router-link>
        </div>
        <RecruitingEventCards v-if="events.length" :events="events" :base="eventsPath" />
        <div v-else class="section-state" role="status">
          <template v-if="eventStatus === 'loading'">正在加载活动…</template>
          <template v-else-if="eventStatus === 'error'">
            活动暂时无法加载 <button type="button" @click="loadEvents">重试</button>
          </template>
          <template v-else>近期暂无已公开的校招活动</template>
        </div>
      </section>

      <section v-if="noticeStatus !== 'loading'" class="notice-section" aria-labelledby="notice-title">
        <h2 id="notice-title"><Bell aria-hidden="true" /> 平台公告</h2>
        <div v-if="notices.length" class="notice-list">
          <button v-for="notice in notices" :key="notice.id" type="button" @click="openNotice(notice)">
            <span>{{ notice.title }}</span>
            <time>{{ formatDate(notice.publishTime) }}</time>
            <TopRight aria-hidden="true" />
          </button>
        </div>
        <p v-else class="section-state">{{ noticeStatus === 'error' ? '暂时无法加载公告' : '暂无公告' }}</p>
      </section>

      <section class="pathway" :aria-label="isStudent ? '求职入口' : '求职与招聘入口'">
        <div class="path-card student-path">
          <Document class="path-icon" aria-hidden="true" />
          <h2>为下一份机会做好准备</h2>
          <p>创建简历、查看职位匹配和投递进度。</p>
          <div class="path-links">
            <router-link :to="studentDestination">
              {{ isStudent ? '管理简历' : user.isLoggedIn ? '进入我的工作台' : '注册学生账号' }}
              <TopRight aria-hidden="true" />
            </router-link>
          </div>
        </div>
        <div v-if="!isStudent" class="path-card company-path">
          <Briefcase class="path-icon" aria-hidden="true" />
          <h2>企业招聘</h2>
          <p>提交企业资质，发布职位并管理候选人、面试和 Offer。</p>
          <div class="path-links">
            <router-link :to="recruitPath">
              查看招聘入口
              <TopRight aria-hidden="true" />
            </router-link>
          </div>
        </div>
      </section>
    </div>

    <el-dialog v-model="noticeVisible" :title="activeNotice?.title" width="min(600px, calc(100% - 32px))" align-center>
      <p class="notice-content">{{ activeNotice?.content }}</p>
      <template #footer>发布于 {{ formatDate(activeNotice?.publishTime, true) }}</template>
    </el-dialog>
  </div>
</template>

<style scoped>
.career-landing { background: var(--career-paper); color: var(--career-ink); }
.calendar-section { margin-block: clamp(38px, 5vw, 76px); }
.landing-hero {
  position: relative;
  isolation: isolate;
  min-height: 626px;
  z-index: 2;
  background: var(--career-night);
  --career-focus: var(--career-highlight);
  color: #f8f9fb;
}
.hero-art { position: absolute; z-index: -1; inset: 0; overflow: hidden; }
.hero-photo, .hero-shade { position: absolute; inset: 0; width: 100%; height: 100%; }
.hero-photo { object-fit: cover; object-position: 52% 63%; }
.hero-shade {
  background:
    linear-gradient(90deg, #081223 0%, #0b1627f5 17%, #0c1728b0 38%, #0d192726 63%, transparent 85%),
    linear-gradient(0deg, #0b142587 0%, transparent 35%);
}
.hero-content { padding-block: 96px 56px; }
.eyebrow {
  display: flex;
  align-items: center;
  gap: 11px;
  color: #e3e9f4;
  font-size: 13px;
  font-weight: 650;
  letter-spacing: .13em;
  margin-bottom: 22px;
}
.eyebrow span { width: 23px; height: 2px; background: var(--career-highlight); }
.hero-content h1 {
  margin: 0;
  font-size: clamp(60px, 7.6vw, 116px);
  line-height: 1.04;
  letter-spacing: -.065em;
  font-weight: 830;
}
.hero-content h1 strong { font-weight: inherit; color: var(--career-highlight); }
.headline-line { display: block; overflow: clip; padding-bottom: .06em; }
.headline-line > * { display: block; }
.hero-summary {
  max-width: 415px;
  margin-top: 24px;
  font-size: clamp(15px, 1.4vw, 17px);
  color: #d6e0f0;
  line-height: 1.8;
}
.hero-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 19px; margin-top: 26px; }
.hero-actions .career-button { min-height: 51px; padding-inline: 20px; }
.hero-secondary {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  padding: 12px 0;
  color: #f4f6fc;
  font-weight: 650;
}
.hero-secondary:hover { color: var(--career-highlight); }
.hero-secondary svg { width: 15px; height: 15px; }
.hero-search { max-width: 490px; margin-top: 29px; }
.search-links { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 11px; }
.search-links a {
  padding: 4px 10px;
  border: 1px solid #ffffff38;
  border-radius: 5px;
  background: #0b14256b;
  color: #e2e8f4;
  font-size: 12px;
}
.search-links a:hover {
  background: var(--career-highlight-hover);
  border-color: var(--career-highlight-hover);
  color: var(--career-on-highlight);
}
.mobile-head { height: 60px; display: flex; align-items: center; justify-content: space-between; border-bottom: 1px solid #ffffff24; }
.mobile-head > a:last-child { display: flex; align-items: center; gap: 6px; padding: 10px 4px; color: #fff; }
.mobile-head > a:last-child svg { width: 14px; height: 14px; }

.landing-sections { padding-block: 52px 76px; }
.mobile-shortcuts {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  margin-bottom: 24px;
}
.mobile-shortcuts a {
  display: flex;
  align-items: center;
  gap: 7px;
  min-height: 44px;
  padding: 8px 10px;
  background: #fff;
  border: 1px solid var(--career-line);
  border-radius: 9px;
  font-size: 13px;
  font-weight: 650;
  white-space: nowrap;
}
.mobile-shortcuts a:hover { background: var(--surface); }
.mobile-shortcuts svg { flex: none; width: 16px; height: 16px; color: var(--career-muted); }
.mobile-shortcuts svg:last-child { width: 13px; height: 13px; margin-left: auto; }
.section-head { display: flex; justify-content: space-between; align-items: flex-end; gap: 12px; margin-bottom: 20px; }
.section-head h2 { margin: 0; font-size: clamp(26px, 3vw, 40px); letter-spacing: -.045em; line-height: 1.25; }
.section-head p { margin-top: 9px; color: var(--career-muted); font-size: 13px; }
.section-head p strong { color: #18233a; font-variant-numeric: tabular-nums; }
.section-head p i { display: inline-block; width: 4px; height: 4px; border-radius: 100%; background: #687688; margin: 0 6px 3px; }
.section-link, .path-links a { display: inline-flex; align-items: center; gap: 7px; width: fit-content; color: inherit; font-weight: 700; }
.section-link { flex: none; padding: 8px 0; white-space: nowrap; border-bottom: 1px solid #aeb8a8; }
.section-link:hover, .path-links a:hover { text-decoration: underline; text-underline-offset: 4px; }
.section-link svg, .path-links svg { width: 16px; height: 16px; }
.job-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px; }
.section-state { padding: 28px 0; color: var(--career-muted); border-top: 1px solid var(--career-line); }
.section-state button { margin-left: 8px; border: 0; background: transparent; color: #294eb0; font: inherit; text-decoration: underline; cursor: pointer; }
.notice-section { margin-top: 46px; }
.notice-section h2 { display: flex; align-items: center; gap: 9px; margin-bottom: 12px; font-size: 21px; }
.notice-section h2 svg { width: 19px; height: 19px; }
.notice-list button {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto 16px;
  align-items: center;
  gap: 14px;
  width: 100%;
  padding: 12px 8px;
  border: 0;
  border-top: 1px solid var(--career-line);
  background: transparent;
  color: var(--career-ink);
  text-align: left;
  font: inherit;
  cursor: pointer;
}
.notice-list button:hover { background: var(--surface); }
.notice-list time { color: var(--career-muted); font-size: 12px; }
.notice-content { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.8; }
.pathway { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; margin-top: 57px; }
.pathway > :only-child { grid-column: 1 / -1; }
.path-card { min-height: 223px; display: flex; flex-direction: column; align-items: flex-start; padding: clamp(18px, 3.5vw, 38px); border-radius: 14px; }
.student-path { background: var(--surface); }
.company-path { background: var(--career-dark-gradient); color: #fff; --career-focus: var(--career-highlight); }
.path-icon { width: 22px; height: 22px; margin-bottom: 19px; }
.company-path .path-icon { color: var(--career-highlight); }
.path-card h2 { font-size: clamp(19px, 2.35vw, 29px); letter-spacing: -.035em; }
.path-card p { margin-top: 8px; font-size: 14px; color: var(--career-muted); }
.company-path p { color: #c3cde0; }
.path-links { display: flex; gap: 15px; flex-wrap: wrap; margin-top: auto; padding-top: 20px; }

@media (prefers-reduced-motion: no-preference) {
  .animate-entrance .hero-photo { animation: photo-arrive 1.25s cubic-bezier(.18,.7,.24,1) both; }
  .animate-entrance .headline-line > * { animation: title-arrive .68s cubic-bezier(.16,.78,.28,1) both; }
  .headline-line:last-child > * { animation-delay: .11s; }
  .animate-entrance :is(.eyebrow, .hero-summary, .hero-actions, .hero-search) {
    animation: content-arrive .58s cubic-bezier(.2,.75,.25,1) backwards;
  }
  .hero-summary { animation-delay: .18s; }
  .hero-actions { animation-delay: .24s; }
  .hero-search { animation-delay: .30s; }
  .animate-entrance .job-grid > * { animation: content-arrive .35s ease-out calc(var(--card-step, 0) * 55ms) backwards; }

  @keyframes photo-arrive {
    from { transform: scale(1.085) translateY(1%); opacity: .72; }
  }
  @keyframes title-arrive {
    from { transform: translateY(105%); opacity: .45; }
  }
  @keyframes content-arrive {
    from { transform: translateY(16px); opacity: 0; }
  }
}

@media (max-width: 1000px) {
  .job-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 640px) {
  .landing-hero { min-height: 0; }
  .hero-photo { object-position: 64% center; }
  .hero-shade {
    background: linear-gradient(90deg, #091122ea, #0b152470 86%),
                linear-gradient(0deg, #0b1529c9, transparent 72%);
  }
  .hero-content { padding-block: 60px 38px; }
  .hero-content h1 { font-size: clamp(57px, 13vw, 76px); }
  .hero-summary { max-width: 305px; margin-top: 17px; }
  .eyebrow { margin-bottom: 16px; font-size: 11px; }
  .hero-actions { margin-top: 20px; }
  .hero-search { margin-top: 20px; }
  .mobile-head + .hero-content { padding-top: 35px; }
  .landing-sections { padding-block: 30px 38px; }
  .job-grid, .pathway { grid-template-columns: minmax(0, 1fr); }
  .pathway { margin-top: 34px; }
  .path-card { min-height: 167px; }
}
</style>
