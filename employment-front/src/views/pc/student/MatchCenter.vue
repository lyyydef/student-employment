<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import ListPagination from '@/components/ListPagination.vue'
import { useLocalPagination } from '@/composables/useLocalPagination'
import { useRouter } from 'vue-router'
import type { EChartsCoreOption } from 'echarts/core'
import { MagicStick, Refresh, Search } from '@element-plus/icons-vue'
import ScoreRing from '@/components/ScoreRing.vue'
import ChartCard from '@/components/ChartCard.vue'
import { palette } from '@/composables/useChart'
import { jobsApi, type MatchItem } from '@/api/job'
import { resumesApi } from '@/api/resume'
import { applicationsApi, type MajorInsight } from '@/api/application'
import { parseJsonArray, parseSkills } from '@/utils/format'

/**
 * 智能匹配中心
 *
 * 🎤 答辩可讲：**算法在后端，可视化在前端**。
 *   后端 `MatchService` 遍历 `JobMatchStrategy` 实现累加得分
 *   （MajorMatchStrategy 专业满分 40 + SkillMatchStrategy 每命中 15 分、上限 60），
 *   前端**不做二次计算**，只把结果"分解可视化"：
 *   圆环表示总分，两条达成条分别表示专业/技能得分来源，
 *   雷达图把"最高分职位"的匹配画像一次画全——
 *   每一分的来路都看得见，前后端在同一张图上接起来。
 *
 * ⚠️ 契约要点：
 *   · `rating` 的真实取值来自 `MatchResult.getRating()`：
 *     高度推荐 / 推荐 / 可以考虑 / 匹配度较低
 *     （API文档 §3.6 示例里的"高度匹配/部分匹配"是错的，别照抄）；
 *   · majorDetail / skillDetail 是 "40/40" 这种"得分/满分"字符串，
 *     前端 split('/') 解析即可；
 *   · 若学生的专业与职位专业是"包含"关系才得满分（MajorMatchStrategy 用 contains）。
 *
 * ⚠️⚠️ 雷达图的口径边界（必须诚实，见模板里的说明条）：
 *   文档 §九 写的是"五维匹配（技能40/学历20/薪资20/地域20）"，
 *   但**后端实际只有两维**（专业 40 + 技能 60，见 MajorMatchStrategy /
 *   SkillMatchStrategy）。所以雷达图绝不去"虚构"学历/薪资/地域三个打分为 0 的轴
 *   ——那会让人以为后端算了五维。这里前两轴用后端真实打分，
 *   另外三轴明确标注为"前端依据简历与投递记录推导的求职状态指标"。
 *   **宁可少画两轴，也不画假数据。**
 */
const router = useRouter()

const loading = ref(true)
const loadError = ref(false)
const list = ref<MatchItem[]>([])
const keyword = ref('')
const skillCount = ref(0)
const showScores = computed(() => skillCount.value > 0)
const hasActivityData = ref(false)

/** "40/40" → 40（百分比） */
function pct(detail: string): number {
  const [got, full] = detail.split('/').map((n) => Number(n))
  if (!full) return 0
  return Math.round((got / full) * 100)
}

/** 后端 rating → el-tag 主题 */
function ratingType(rating: string): 'success' | 'warning' | 'primary' | 'info' {
  if (rating.includes('高度')) return 'success'
  if (rating.includes('推荐')) return 'primary'
  if (rating.includes('可以')) return 'warning'
  return 'info'
}

const visibleJobs = computed(() => showScores.value
  ? list.value
  : list.value.filter((item) => pct(item.majorDetail) > 0))

const filtered = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  if (!kw) return visibleJobs.value
  return visibleJobs.value.filter(
    (m) =>
      m.jobTitle.toLowerCase().includes(kw) ||
      (m.companyName ?? '').toLowerCase().includes(kw),
  )
})
const resultPages = useLocalPagination(filtered)
watch(keyword, () => { resultPages.page.value = 1 })

const highCount = computed(() => list.value.filter((item) => item.rating === '高度推荐').length)

async function load() {
  loading.value = true
  loadError.value = false
  try {
    const [matches, resumes, apps] = await Promise.allSettled([
      jobsApi.match(),
      resumesApi.list(),
      applicationsApi.list({ pageNum: 1, pageSize: 100 }),
    ])
    if (matches.status === 'rejected' || resumes.status === 'rejected') {
      loadError.value = true
      return
    }
    list.value = matches.value
    // 简历列表按默认、创建时间、ID 排序，和后端用于匹配的选择规则一致。
    const resume = resumes.value[0]
    skillCount.value = parseSkills(resume?.skillJson).filter(Boolean).length
    // 简历完善度：教育、项目、技能、附件各 25%。
    resumeScore.value = [
      parseJsonArray(resume?.educationJson).length,
      parseJsonArray(resume?.projectJson).length,
      skillCount.value,
      resume?.attachments?.length ?? 0,
    ].filter(Boolean).length * 25
    hasActivityData.value = apps.status === 'fulfilled'
    if (apps.status === 'fulfilled') {
      const all = apps.value.list
      // 投递活跃度：10 个投递为满分（与"每日最多投 10 个"的量级呼应）
      applyScore.value = Math.min(100, Math.round((all.length / 10) * 100))
      // 面试进展：进入面试及以后（含 Offer/录用）的占比，50% 记满分
      const advanced = all.filter((a) =>
        ['INTERVIEWING', 'OFFER_PENDING', 'HIRED'].includes(a.status),
      ).length
      interviewScore.value = all.length
        ? Math.min(100, Math.round((advanced / all.length / 0.5) * 100))
        : 0
    }
  } finally {
    loading.value = false
  }
}

/* ══════════ 匹配画像雷达 ══════════
   五轴中只有前两轴来自后端打分（专业/技能），另三轴是前端依据
   "简历 + 投递记录"推导的求职状态指标——模板里有明确的口径说明条。 */

/** 取最高分职位作为雷达图样本（列表已按匹配度降序） */
const topMatch = computed(() => list.value[0] ?? null)
const showRadar = computed(() => showScores.value && hasActivityData.value && topMatch.value !== null)

/** 简历完善度（与工作台同一算法：教育/项目/技能/附件 各 25%） */
const resumeScore = ref(0)
/** 投递活跃度：以 10 个投递为满分（与"每日最多投 10 个"的量级呼应） */
const applyScore = ref(0)
/** 面试进展：进入面试及以后的比例，以 50% 为满分 */
const interviewScore = ref(0)

function buildRadar(): EChartsCoreOption | null {
  const top = topMatch.value
  if (!top) return null
  const c = palette()
  const values = [pct(top.majorDetail), pct(top.skillDetail), resumeScore.value, applyScore.value, interviewScore.value]
  return {
    tooltip: { trigger: 'item' },
    radar: {
      center: ['50%', '54%'],
      radius: '64%',
      indicator: [
        { name: '专业匹配', max: 100 },
        { name: '技能匹配', max: 100 },
        { name: '简历完善度', max: 100 },
        { name: '投递活跃度', max: 100 },
        { name: '面试进展', max: 100 },
      ],
      axisName: { color: c.secondary, fontSize: 12 },
      splitLine: { lineStyle: { color: c.border } },
      axisLine: { lineStyle: { color: c.border } },
      splitArea: {
        areaStyle: { color: [c.primaryWash, c.accentWash] },
      },
    },
    series: [
      {
        type: 'radar',
        symbolSize: 6,
        data: [
          {
            value: values,
            name: '匹配画像',
            lineStyle: { width: 2.5, color: c.primary },
            itemStyle: { color: c.primary },
            areaStyle: { color: c.primaryFill },
          },
        ],
      },
    ],
  }
}

const majorInsight = ref<MajorInsight | null>(null)

onMounted(async () => {
  await load()
  majorInsight.value = await applicationsApi.majorInsight().catch(() => null)
})
</script>

<template>
  <div v-loading="loading" class="match-page">
    <!-- 头部说明 -->
    <div class="toolbar">
      <div class="left">
        <h2><el-icon><MagicStick /></el-icon>智能匹配</h2>
        <p class="sub">根据当前专业和默认简历推荐在招职位</p>
      </div>
      <div class="right">
        <el-input
          v-model="keyword"
          placeholder="筛选职位 / 企业"
          clearable
          :prefix-icon="Search"
          class="w220"
        />
        <el-button :icon="Refresh" :loading="loading" @click="load">更新推荐</el-button>
          <el-button @click="router.push('/student/career?tab=preference')">求职意向</el-button>
      </div>
    </div>

    <section v-if="majorInsight" class="major-insight" aria-label="同专业就业情报">
      <header>
        <b>{{ majorInsight.major || '同专业' }}同学的去向</b>
        <span v-if="majorInsight.dataSufficient">{{ majorInsight.peerCount }} 位同学 · {{ majorInsight.sampleSize }} 条投递 · 不含你本人</span>
      </header>
      <p v-if="!majorInsight.dataSufficient">{{ majorInsight.hint }}</p>
      <div v-else class="major-grid">
        <article>
          <h3>投递最多的企业</h3>
          <p v-for="item in majorInsight.topCompanies" :key="item.name">{{ item.name }} <b>{{ item.count }}</b></p>
          <p v-if="!majorInsight.topCompanies.length">暂无</p>
        </article>
        <article>
          <h3>更容易拿到 Offer 的职位</h3>
          <p v-for="item in majorInsight.topOfferJobs" :key="item.name">{{ item.name }} <b>{{ item.count }}</b></p>
          <p v-if="!majorInsight.topOfferJobs.length">同专业还没有 Offer 样本</p>
        </article>
      </div>
    </section>

    <!-- 概览条 -->
    <el-alert
      v-if="loadError"
      type="error"
      :closable="false"
      show-icon
      class="mb16"
      title="暂时无法读取匹配结果或简历"
    >
      <template #default>
        <el-button link type="primary" @click="load">重新加载</el-button>
      </template>
    </el-alert>

    <el-alert
      v-if="!loading && !loadError && !showScores"
      type="info"
      :closable="false"
      show-icon
      class="mb16 major-recommendation"
      title="当前为专业推荐"
    >
      <template #default>
        职位根据注册资料中的专业筛选。补充默认简历的技能后，可查看匹配分。
        <el-button link type="primary" @click="router.push('/student/resume')">补充简历技能</el-button>
      </template>
    </el-alert>

    <div v-if="!loadError && showScores && list.length" class="summary">
      <span class="s-item">
        共 <b>{{ list.length }}</b> 个已审核职位参与匹配
      </span>
      <span class="s-item">
        高度推荐 <b class="accent">{{ highCount }}</b> 个
      </span>
      <span class="s-item">
        技能清单 <b>{{ skillCount }}</b> 项
      </span>
    </div>

    <!-- 🎤 匹配雷达图（文档 §一/§五/§九.3 要求的"雷达图匹配可视化"）-->
    <ChartCard
      v-if="!loadError && showRadar && topMatch"
      title="匹配画像雷达"
      :note="`以最高分职位《${topMatch.jobTitle}》为例`"
      :height="320"
      :build="buildRadar"
      class="mb16"
    />

    <el-alert
      v-if="!loadError && showRadar"
      type="info"
      :closable="false"
      class="mb16 radar-note"
      title="如何读这张图"
    >
      <template #default>
        专业和技能两项对应这个职位的匹配分。其余三项概括你的简历、投递和面试进度。
      </template>
    </el-alert>

    <!-- 匹配卡片 -->
    <div v-if="!loadError && filtered.length" class="cards">
      <el-card
        v-for="m in resultPages.shown.value"
        :key="m.jobId"
        shadow="hover"
        class="match-card"
        @click="router.push(`/student/jobs/${m.jobId}`)"
      >
        <div class="top">
          <ScoreRing v-if="showScores" :score="m.matchScore" />
          <div class="info">
            <div class="jtitle" :title="m.jobTitle">{{ m.jobTitle }}</div>
            <div class="company">🏢 {{ m.companyName || '未知企业' }}</div>
            <div class="badges">
              <el-tag v-if="showScores" :type="ratingType(m.rating)" size="small" effect="dark">{{ m.rating }}</el-tag>
              <el-tag v-else type="info" size="small" effect="plain">专业相符</el-tag>
              <span class="salary">{{ m.salary || '面议' }}</span>
            </div>
          </div>
        </div>

        <div v-if="showScores" class="details">
          <div class="d-row">
            <span class="d-label">专业匹配</span>
            <el-progress
              :percentage="pct(m.majorDetail)"
              :stroke-width="8"
              :show-text="false"
              class="bar"
            />
            <span class="d-score">{{ m.majorDetail }}</span>
          </div>
          <div class="d-row">
            <span class="d-label">技能匹配</span>
            <el-progress
              :percentage="pct(m.skillDetail)"
              :stroke-width="8"
              :show-text="false"
              color="var(--accent)"
              class="bar"
            />
            <span class="d-score">{{ m.skillDetail }}</span>
          </div>
        </div>
      </el-card>
    </div>

    <el-empty
      v-else-if="!loading && !loadError && visibleJobs.length"
      description="没有符合当前筛选条件的职位"
      :image-size="80"
    />
    <el-empty
      v-else-if="!loading && !loadError"
      :description="showScores ? '暂无在招职位' : '暂无符合当前专业的在招职位'"
      :image-size="90"
    >
      <el-button type="primary" plain @click="router.push('/student/jobs')">浏览职位大厅</el-button>
    </el-empty>
    <ListPagination v-if="!loading && !loadError" v-bind="resultPages.props.value" style="margin-top: 16px"
                    @current-change="resultPages.page.value = $event" @size-change="resultPages.changeSize" />
  </div>
</template>

<style scoped lang="scss">
.toolbar {
  @include flex-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 14px;

  h2 {
    display: flex;
    align-items: center;
    gap: 8px;
    font-size: 18px;
    color: $ink;
  }

  .sub {
    margin-top: 6px;
    font-size: 12px;
    color: $text-muted;
  }

  .right {
    display: flex;
    gap: 10px;
  }
}

.w220 {
  width: 220px;
}

.major-insight {
  margin-bottom: 14px;
  padding: 14px 16px;
  background: #fff;
  border: 1px solid $border;
  border-radius: $radius;

  header {
    display: flex;
    justify-content: space-between;
    gap: 12px;
    margin-bottom: 8px;
    color: $ink;
  }

  span,
  p {
    color: $text-muted;
    font-size: 12.5px;
  }
}

.major-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;

  h3 {
    margin: 0 0 6px;
    font-size: 13px;
    color: $ink;
  }

  p {
    display: flex;
    justify-content: space-between;
    margin: 4px 0;
  }
}

.summary {
  display: flex;
  gap: 24px;
  flex-wrap: wrap;
  padding: 12px 18px;
  margin-bottom: 16px;
  border-radius: $radius;
  background: $surface;
  font-size: 13px;
  color: $text-secondary;

  b {
    color: $primary;
    font-size: 15px;
    font-variant-numeric: tabular-nums;

    &.accent {
      color: $accent;
    }
  }
}

.mb16 {
  margin-bottom: 16px;
}

/* 雷达图口径说明（比图本身更重要：说清哪两轴是后端真实打分） */
.radar-note {
  :deep(.el-alert__content) {
    font-size: 12.5px;
    line-height: 1.85;

    b {
      color: $primary;
    }
  }
}

.cards {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(400px, 1fr));
  gap: 16px;
}

.match-card {
  @include card;
  cursor: pointer;
  transition: all 0.16s ease;

  :deep(.el-card__body) {
    padding: 18px;
  }

  &:hover {
    border-color: $primary;
    box-shadow: $shadow;
    transform: translateY(-2px);

    .jtitle {
      color: $primary;
    }
  }
}

.top {
  display: flex;
  gap: 16px;
  align-items: center;
}

.info {
  flex: 1;
  min-width: 0;
}

.jtitle {
  font-size: 16px;
  font-weight: 600;
  color: $ink;
  transition: color 0.16s ease;
  @include ellipsis;
}

.company {
  margin-top: 5px;
  font-size: 12.5px;
  color: $text-secondary;
  @include ellipsis;
}

.badges {
  margin-top: 9px;
  display: flex;
  align-items: center;
  gap: 10px;
}

.salary {
  font-size: 14px;
  font-weight: 700;
  color: $accent;
}

.details {
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px dashed $border;
  display: grid;
  gap: 9px;
}

.d-row {
  display: flex;
  align-items: center;
  gap: 10px;

  .d-label {
    width: 62px;
    flex-shrink: 0;
    font-size: 12px;
    color: $text-secondary;
  }

  .bar {
    flex: 1;
    min-width: 0;
  }

  .d-score {
    width: 52px;
    flex-shrink: 0;
    text-align: right;
    font-size: 12px;
    color: $ink;
    font-variant-numeric: tabular-nums;
  }
}

@media (max-width: 900px) {
  .cards {
    grid-template-columns: 1fr;
  }

  .toolbar .right {
    width: 100%;

    .w220 {
      flex: 1;
    }
  }
}
</style>
