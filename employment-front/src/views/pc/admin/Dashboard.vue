<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import type { EChartsCoreOption } from 'echarts/core'
import { Refresh } from '@element-plus/icons-vue'
import ChartCard from '@/components/ChartCard.vue'
import {
  statsApi,
  type FunnelStage,
  type HotJob,
  type MajorRate,
  type StatSummary,
  type TrendPoint,
} from '@/api/admin'
import { cssVar, palette } from '@/composables/useChart'

/**
 * 数据看板（ECharts 五图）
 *
 * 🎤 答辩可讲（口径分级叙事）：
 *   本页五个指标全部来自后端聚合接口（`StatisticsService` 直接 count），
 *   是**全量权威口径**；而企业端工作台是"前端聚合最近 100 条"的**下限估计**。
 *   同一批业务数据、两种口径，各自标注清楚——不是重复劳动，是受众不同：
 *   管理员要的是治理全貌，企业要的是自己的一亩三分地。
 *
 * ⚠️ 一个必须在前端兜底的实测问题：
 *   `employmentRateByMajor` 后端是**遍历学生逐个产出**的（未按专业 group by），
 *   所以 52 个学生会出现 52 条同名记录。这里必须在前端按专业合并再画图，
 *   否则柱状图会出现几十个同名类目。详见 aggregateByMajor()。
 */
const loading = ref(true)
/**
 * 取数失败提示（空字符串表示无错误）。
 * ⚠️ 存在的意义：早期"请求失败"与"本来就没数据"在界面上**长得一模一样**
 *    （都是空图），用户无法判断是后端挂了还是真的没数据。
 *    把失败原因显式说出来，能把"页面坏了"变成"可操作的重试"。
 */
const loadError = ref('')
const summary = ref<StatSummary | null>(null)
const majorRaw = ref<MajorRate[]>([])
const hotJobs = ref<HotJob[]>([])
const trend = ref<TrendPoint[]>([])
const funnel = ref<FunnelStage[]>([])

/** 数字卡片 */
const cards = computed(() => {
  const s = summary.value
  return [
    { key: 'students', label: '注册学生', value: s?.totalStudents ?? 0, icon: 'user', tone: 'primary' },
    { key: 'companies', label: '入驻企业', value: s?.totalCompanies ?? 0, icon: 'OfficeBuilding', tone: 'accent' },
    { key: 'jobs', label: '在招职位', value: s?.totalJobs ?? 0, icon: 'Tickets', tone: 'primary' },
    { key: 'applications', label: '累计投递', value: s?.totalApplications ?? 0, icon: 'TakeawayBox', tone: 'primary' },
    { key: 'interviewing', label: '面试中', value: s?.totalInterviewing ?? 0, icon: 'SuitcaseLine', tone: 'warning' },
    { key: 'hired', label: '已就业学生', value: s?.totalHired ?? 0, icon: 'DocumentChecked', tone: 'accent' },
  ]
})
/**
 * 按专业合并（前端兜底）
 * 后端逐学生产出 → 同名多条；这里按 major 累加 applied/hired 并重算 rate。
 */
function aggregateByMajor(list: MajorRate[]) {
  const map = new Map<string, { major: string; applied: number; hired: number }>()
  for (const item of list) {
    const key = item.major?.trim() || '未填写'
    const cur = map.get(key) ?? { major: key, applied: 0, hired: 0 }
    cur.applied += item.applied ?? 0
    cur.hired += item.hired ?? 0
    map.set(key, cur)
  }
  return [...map.values()]
    .map((x) => ({
      ...x,
      rateValue: x.applied > 0 ? Number(((x.hired * 100) / x.applied).toFixed(1)) : 0,
    }))
    .sort((a, b) => b.rateValue - a.rateValue)
    .slice(0, 10) // 类专业过多时只画前 10，避免类目挤压
}

const majorAgg = computed(() => aggregateByMajor(majorRaw.value))

/** 合并是否真的生效（用于在页面上提示口径） */
const majorNote = computed(() => {
  const raw = majorRaw.value.length
  const merged = majorAgg.value.length
  return raw > merged ? `后端返回 ${raw} 条，前端按专业合并为 ${merged} 类专业` : ''
})

/* ══════════════ 五个图的 option ══════════════ */

/** ① 各专业就业率（横向柱状图：专业名较长，横向更易读） */
function buildMajor(): EChartsCoreOption | null {
  const data = majorAgg.value
  if (!data.length) return null
  const c = palette()
  return {
    grid: { left: 8, right: 46, top: 12, bottom: 8, containLabel: true },
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      formatter: (p: unknown) => {
        const arr = p as { name: string; value: number; dataIndex: number }[]
        const item = data[arr[0]?.dataIndex ?? 0]
        if (!item) return ''
        return `${item.major}<br/>就业率 <b>${item.rateValue}%</b><br/>投递 ${item.applied} · 录用 ${item.hired}`
      },
    },
    xAxis: {
      type: 'value',
      max: 100,
      axisLabel: { formatter: '{value}%', color: c.secondary },
      splitLine: { lineStyle: { color: c.border, type: 'dashed' } },
    },
    yAxis: {
      type: 'category',
      // 反转让最高分显示在最上方
      data: data.map((x) => x.major).reverse(),
      axisLabel: { color: c.secondary, width: 92, overflow: 'truncate' },
      axisLine: { lineStyle: { color: c.border } },
      axisTick: { show: false },
    },
    series: [
      {
        type: 'bar',
        data: data.map((x) => x.rateValue).reverse(),
        barMaxWidth: 18,
        itemStyle: {
          borderRadius: [0, 4, 4, 0],
          color: {
            type: 'linear',
            x: 0,
            y: 0,
            x2: 1,
            y2: 0,
            colorStops: [
              { offset: 0, color: c.primary },
              { offset: 1, color: c.steel },
            ],
          },
        },
        label: { show: true, position: 'right', formatter: '{c}%', color: c.secondary, fontSize: 11 },
      },
    ],
  }
}

/** ② 热门职位 Top10（横向柱状 + 投递量） */
function buildHot(): EChartsCoreOption | null {
  const data = hotJobs.value
  if (!data.length) return null
  const c = palette()
  const top = data.slice(0, 10)
  return {
    grid: { left: 8, right: 40, top: 12, bottom: 8, containLabel: true },
    tooltip: {
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      formatter: (p: unknown) => {
        const arr = p as { dataIndex: number }[]
        const item = top[arr[0]?.dataIndex ?? 0]
        if (!item) return ''
        return `${item.title}<br/>${item.companyName}<br/>投递 <b>${item.applicationCount}</b> 次`
      },
    },
    xAxis: {
      type: 'value',
      axisLabel: { color: c.secondary },
      splitLine: { lineStyle: { color: c.border, type: 'dashed' } },
    },
    yAxis: {
      type: 'category',
      data: top.map((x) => x.title).reverse(),
      axisLabel: { color: c.secondary, width: 100, overflow: 'truncate' },
      axisLine: { lineStyle: { color: c.border } },
      axisTick: { show: false },
    },
    series: [
      {
        type: 'bar',
        data: top.map((x) => x.applicationCount).reverse(),
        barMaxWidth: 16,
        itemStyle: { borderRadius: [0, 4, 4, 0], color: c.steel },
        label: { show: true, position: 'right', color: c.secondary, fontSize: 11 },
      },
    ],
  }
}

/** ③ 近 7 天投递趋势（折线 + 面积渐变） */
function buildTrend(): EChartsCoreOption | null {
  const data = trend.value
  if (!data.length) return null
  const c = palette()
  return {
    grid: { left: 8, right: 20, top: 18, bottom: 8, containLabel: true },
    tooltip: { trigger: 'axis', formatter: '{b}<br/>投递 <b>{c}</b> 次' },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: data.map((x) => x.date.slice(5)), // 只显示 MM-DD，避免拥挤
      axisLabel: { color: c.secondary },
      axisLine: { lineStyle: { color: c.border } },
    },
    yAxis: {
      type: 'value',
      minInterval: 1,
      axisLabel: { color: c.secondary },
      splitLine: { lineStyle: { color: c.border, type: 'dashed' } },
    },
    series: [
      {
        type: 'line',
        smooth: true,
        symbolSize: 7,
        data: data.map((x) => x.count),
        lineStyle: { width: 3, color: c.primary },
        itemStyle: { color: c.primary, borderWidth: 2, borderColor: '#fff' },
        areaStyle: {
          color: {
            type: 'linear',
            x: 0,
            y: 0,
            x2: 0,
            y2: 1,
            colorStops: [
              { offset: 0, color: c.primaryFill },
              { offset: 1, color: c.primaryWash },
            ],
          },
        },
      },
    ],
  }
}

/** ④ 招聘转化漏斗 */
function buildFunnel(): EChartsCoreOption | null {
  const data = funnel.value
  if (!data.length) return null
  const c = palette()
  const colors = [c.primary, c.steel, c.plum, c.earth, c.secondarySeries]
  return {
    tooltip: { trigger: 'item', formatter: '{b}<br/><b>{c}</b> 人' },
    series: [
      {
        type: 'funnel',
        left: '6%',
        right: '6%',
        top: 12,
        bottom: 12,
        minSize: '22%',
        sort: 'descending',
        gap: 3,
        label: {
          show: true,
          position: 'inside',
          formatter: '{b}  {c}',
          color: '#fff',
          fontSize: 12,
        },
        itemStyle: { borderColor: '#fff', borderWidth: 1 },
        data: data.map((x, i) => ({
          name: x.stage,
          value: x.count,
          itemStyle: { color: colors[i % colors.length] },
        })),
      },
    ],
  }
}

/** ⑤ 投递状态分布（环形饼图：把漏斗另一视角呈现为"占比"） */
function buildPie(): EChartsCoreOption | null {
  const data = funnel.value.filter((x) => x.count > 0)
  if (!data.length) return null
  const c = palette()
  const colors = [c.primary, c.steel, c.plum, c.earth, c.secondarySeries]
  return {
    tooltip: { trigger: 'item', formatter: '{b}<br/><b>{c}</b> ({d}%)' },
    legend: {
      orient: 'vertical',
      right: 6,
      top: 'center',
      textStyle: { color: c.secondary, fontSize: 12 },
      itemWidth: 10,
      itemHeight: 10,
    },
    series: [
      {
        type: 'pie',
        radius: ['46%', '70%'],
        center: ['36%', '50%'],
        avoidLabelOverlap: true,
        label: { show: false },
        labelLine: { show: false },
        itemStyle: { borderColor: '#fff', borderWidth: 2 },
        data: data.map((x, i) => ({
          name: x.stage,
          value: x.count,
          itemStyle: { color: colors[i % colors.length] },
        })),
      },
    ],
  }
}

/* ══════════════ 取数 ══════════════ */
async function loadAll() {
  loading.value = true
  try {
    /**
     * ⚠️ 必须包 try/finally（踩过的坑）：
     *    `Promise.allSettled` 只保证"每个请求都有结果"，但请求层的 `http`
     *    在 401/网络错误时是 **reject**（而不是返回一个 rejected 的 settled 项被吞掉）——
     *    这里 `await` 会直接把异常抛出去。早期没有 try/finally，
     *    一旦抛错 `loading.value = false` 就永远执行不到，
     *    于是**五张图永远停在"加载中"**，且页面没有任何提示。
     *    现在无论成功失败都会收尾，并把失败原因显示出来。
     */
    const [s, m, h, t, f] = await Promise.allSettled([
      statsApi.summary(),
      statsApi.majorRate(),
      statsApi.hotJobs(),
      statsApi.trend7d(),
      statsApi.funnel(),
    ])
    if (s.status === 'fulfilled') summary.value = s.value
    if (m.status === 'fulfilled') majorRaw.value = m.value ?? []
    if (h.status === 'fulfilled') hotJobs.value = h.value ?? []
    if (t.status === 'fulfilled') trend.value = t.value ?? []
    if (f.status === 'fulfilled') funnel.value = f.value ?? []

    // 部分失败时给出明确提示，避免"看着像没数据"其实是请求挂了
    const rejected = [s, m, h, t, f].filter((r) => r.status === 'rejected')
    loadError.value =
      rejected.length === 0
        ? ''
        : rejected.length === 5
          ? '统计数据获取失败，请检查后端服务与登录状态后点击「刷新」重试'
          : `有 ${rejected.length} 项统计获取失败，可点击「刷新」重试`
  } catch {
    // 兜底：请求层抛出（如 401 且无 refreshToken）时也要收尾
    loadError.value = '统计数据获取失败，请检查后端服务与登录状态后点击「刷新」重试'
  } finally {
    loading.value = false
  }
}

/** 漏斗总计（用于卡片下方的转化率提示） */
const funnelInfo = computed(() => {
  const list = funnel.value
  if (!list.length) return null
  const first = list[0]?.count ?? 0
  const last = list[list.length - 1]?.count ?? 0
  return {
    first,
    last,
    rate: first > 0 ? ((last * 100) / first).toFixed(1) : '0.0',
  }
})

onMounted(loadAll)
</script>

<template>
  <div class="dash">
    <div class="toolbar">
      <div class="left">
        <h2>数据看板</h2>
      </div>
      <el-button :icon="Refresh" :loading="loading" @click="loadAll">刷新</el-button>
    </div>

    <!-- 取数失败提示（区别于"本来就没数据"） -->
    <el-alert
      v-if="loadError"
      type="error"
      :closable="false"
      show-icon
      class="mb16"
      :title="loadError"
    >
      <template #default>
        常见原因：后端服务（:8080）未启动，或登录状态已过期。可点击右上角「刷新」重试。
      </template>
    </el-alert>

    <!-- 数字卡片 -->
    <el-row :gutter="14" class="mb16">
      <el-col v-for="c in cards" :key="c.key" :xs="12" :sm="8" :md="4">
        <el-card class="num-card" shadow="hover" :class="c.tone">
          <span class="metric-icon"><AppIcon :name="c.icon" :size="21" /></span>
          <b>{{ c.value }}</b>
          <span class="label">{{ c.label }}</span>
        </el-card>
      </el-col>
    </el-row>

    <!-- 就业率总览条 -->
    <div v-if="summary" class="rate-bar">
      <div class="rb-item">
        <span class="rb-label">整体就业率</span>
        <b class="rb-value">{{ summary.employmentRate }}</b>
        <span class="rb-note">已录用学生 / 有过投递的学生</span>
      </div>
      <el-divider direction="vertical" />
      <div class="rb-item">
        <span class="rb-label">投递 → 录用转化</span>
        <b class="rb-value accent">{{ funnelInfo ? funnelInfo.rate + '%' : '-' }}</b>
        <span class="rb-note">
          {{ funnelInfo?.last ?? 0 }} / {{ funnelInfo?.first ?? 0 }}
        </span>
      </div>
      <el-divider direction="vertical" />
      <div class="rb-item">
        <span class="rb-label">面试中 / 录用</span>
        <b class="rb-value">{{ summary.totalInterviewing }} / {{ summary.totalHired }}</b>
        <span class="rb-note">进行中的机会</span>
      </div>
    </div>

    <!-- 图表栅格 -->
    <el-row :gutter="14">
      <el-col :md="12" :xs="24">
        <ChartCard
          title="各专业就业率"
          :note="majorNote"
          :height="320"
          :build="buildMajor"
          :loading="loading"
        />
      </el-col>
      <el-col :md="12" :xs="24">
        <ChartCard
          title="热门职位 Top10"
          note="按投递量降序"
          :height="320"
          :build="buildHot"
          :loading="loading"
        />
      </el-col>
      <el-col :md="12" :xs="24">
        <ChartCard
          title="近 7 天投递趋势"
          note="每日投递量"
          :height="300"
          :build="buildTrend"
          :loading="loading"
        />
      </el-col>
      <el-col :md="12" :xs="24">
        <ChartCard
          title="招聘转化漏斗"
          note="已投递 → 已查看 → 面试中 → 待确认 Offer → 已录用"
          :height="300"
          :build="buildFunnel"
          :loading="loading"
        />
      </el-col>
      <el-col :md="12" :xs="24">
        <ChartCard
          title="投递状态分布"
          note="漏斗的数量占比视角"
          :height="300"
          :build="buildPie"
          :loading="loading"
        />
      </el-col>
      <el-col :md="12" :xs="24">
        <el-card shadow="never" class="tips-card">
          <template #header><b>📖 指标口径说明</b></template>
          <ul class="tips">
            <li>
              <b>整体就业率</b> = 已录用 / （投递总数 − 已撤回），
              在招职位与入驻企业均只计<b>审核通过</b>的
            </li>
            <li>
              <b>各专业就业率</b> 后端按学生逐条产出，本页已在前端按专业合并后重算，
              仅展示前 10 类
            </li>
            <li><b>招聘转化漏斗</b> 各阶段取当前处于该状态的投递数（非历史累计）</li>
            <li>
              这些数字来自后端聚合（全量权威）；企业端工作台是"前端聚合最近 100 条"的
              <b>下限估计</b>——两种口径有意分级
            </li>
            <li>Caffeine 缓存 5 分钟过期，演示时若刚造完数据可稍等或重启后端</li>
          </ul>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<style scoped lang="scss">
.toolbar {
  @include flex-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 14px;

  h2 {
    font-size: 18px;
    color: $ink;
  }

  .sub {
    font-size: 12.5px;
    color: $text-muted;
  }
}

.mb16 {
  margin-bottom: 16px;
}

/* 数字卡片 */
.num-card {
  @include card;
  text-align: center;
  transition: all 0.16s ease;

  :deep(.el-card__body) {
    padding: 14px 8px;
    display: grid;
    gap: 4px;
  }

  .metric-icon {
    justify-self: center;
    display: grid;
    place-items: center;
    width: 36px;
    height: 36px;
    margin-bottom: 4px;
    border-radius: $radius;
    background: $surface;
    color: $primary;
  }

  b {
    font-size: 24px;
    line-height: 1.15;
    color: $primary;
    font-variant-numeric: tabular-nums;
  }

  .label {
    font-size: 12px;
    color: $text-secondary;
  }

  &.accent .metric-icon {
    background: $highlight-surface;
    color: $accent;
  }

  &.accent b {
    color: $accent;
  }

  &.warning .metric-icon {
    background: rgba($warning, .10);
    color: $warning;
  }

  &.warning b {
    color: $warning;
  }

  &:hover {
    transform: translateY(-2px);
    box-shadow: $shadow;
  }
}

/* 就业率总览条 */
.rate-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  padding: 14px 20px;
  margin-bottom: 16px;
  border-radius: $radius;
  background: linear-gradient(100deg, $surface, $bg-page);
  border: 1px solid $border;
}

.rb-item {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex-wrap: wrap;
}

.rb-label {
  font-size: 12.5px;
  color: $text-secondary;
}

.rb-value {
  font-size: 20px;
  color: $primary;
  font-variant-numeric: tabular-nums;

  &.accent {
    color: $accent;
  }
}

.rb-note {
  font-size: 11.5px;
  color: $text-muted;
}

/* 说明卡 */
.tips-card {
  @include card;
  height: 300px;
  overflow: auto;

  :deep(.el-card__header) {
    padding: 13px 18px;
    border-bottom: 1px solid $border-light;

    b {
      font-size: 14.5px;
      color: $ink;
    }
  }

  :deep(.el-card__body) {
    padding: 14px 18px;
  }
}

.tips {
  list-style: none;
  display: grid;
  gap: 10px;
  font-size: 12.5px;
  line-height: 1.8;
  color: $text-secondary;

  li {
    position: relative;
    padding-left: 14px;

    &::before {
      content: '';
      position: absolute;
      left: 0;
      top: 8px;
      width: 5px;
      height: 5px;
      border-radius: 50%;
      background: $accent;
    }

    b {
      color: $ink;
    }
  }
}

@media (max-width: $bp-lg) {
  .tips-card {
    height: auto;
  }
}
</style>
