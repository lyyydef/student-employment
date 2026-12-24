<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed } from 'vue'
import { OfficeBuilding, TopRight } from '@element-plus/icons-vue'
import JobTagList from '@/components/JobTagList.vue'
import type { JobVO } from '@/api/job'
import { formatFromNow, formatSalary, truncate } from '@/utils/format'

/**
 * 职位卡片（门户 / 学生端共用）
 *
 * 🎤 答辩可讲：`linkTo` 预留自定义跳转目标——门户点卡片进 `/jobs/:id`，
 * 学生端点卡片进 `/student/jobs/:id`（同一份 UI，两种动线），
 * 所以这个组件零改动就能被两个端复用，不需要复制一份"学生版卡片"。
 */
const props = defineProps<{
  job: JobVO
  /** 自定义跳转目标；不传则跳门户职位详情 */
  linkTo?: string
  searchTo?: string
}>()

/** 企业名首字，作为无 logo 时的头像占位（比灰色方块更有辨识度） */
const initial = computed(() => props.job.companyName?.trim().charAt(0) || '企')

const avatarColors = ['var(--primary)', 'var(--accent)', 'var(--chart-steel)', 'var(--chart-plum)']

/** 按企业名稳定映射到品牌色板。 */
const avatarTone = computed(() => {
  const name = props.job.companyName || ''
  let hash = 0
  for (let i = 0; i < name.length; i++) hash = (hash * 31 + name.charCodeAt(i)) % avatarColors.length
  return { background: avatarColors[hash] }
})

</script>

<template>
  <article class="job-card">
    <header class="head">
      <div class="avatar" :style="avatarTone">{{ initial }}</div>
      <div class="headline">
        <h3 class="title" :title="job.title">
          <router-link class="job-details-link" :to="linkTo ?? '/jobs/' + job.id">{{ job.title }}</router-link>
        </h3>
        <div class="company">
          <el-icon class="icon"><OfficeBuilding /></el-icon>
          <router-link v-if="job.companyPublished" class="cname company-link"
                       :to="(linkTo?.startsWith('/m/') ? '/m' : '') + '/companies/' + job.companyId">
            {{ job.companyName }}
          </router-link>
          <span v-else class="cname" :title="job.companyName || ''">{{ job.companyName || '未知企业' }}</span>
        </div>
      </div>
      <div class="salary">{{ formatSalary(job.salary) }}</div>
    </header>

    <p v-if="job.conditions" class="conditions">
      <span v-for="item in [job.conditions.city, job.conditions.jobType, job.conditions.education,
        job.conditions.deadline && job.conditions.deadline + ' 截止'].filter(Boolean)" :key="item">{{ item }}</span>
    </p>
    <p class="desc">{{ truncate(job.description, 66) }}</p>

    <footer class="foot">
      <JobTagList :job="job" :search-to="searchTo ?? '/jobs'" compact />
      <div class="card-meta">
        <time class="time">{{ formatFromNow(job.createTime) }}</time>
        <TopRight class="card-arrow" aria-hidden="true" />
      </div>
    </footer>
  </article>
</template>

<style scoped lang="scss">
.job-card {
  @include card;
  display: block;
  color: var(--career-ink);
  border: 1px solid var(--career-line);
  border-radius: 12px;
  box-shadow: none;
  position: relative;
  height: 100%;
  padding: 18px;
  cursor: pointer;
  overflow: hidden;
  transition:
    transform 0.18s ease,
    box-shadow 0.18s ease,
    border-color 0.18s ease;

  // 顶部品牌色条：hover 时从左向右展开，给卡片一个"被激活"的信号
  &::before {
    content: '';
    position: absolute;
    inset: 0 auto auto 0;
    height: 3px;
    width: 0;
    background: var(--career-highlight);
    transition: width 0.28s ease;
  }

  &:hover,
  &:focus-visible {
    transform: translateY(-3px);
    box-shadow: $shadow;
    border-color: rgba($accent, 0.52);

    &::before {
      width: 100%;
    }

    .title {
      color: $primary;
    }
  }
}

.card-arrow {
  width: 15px;
  height: 15px;
  flex: none;
  color: $text-secondary;
}

.job-details-link::after {
  content: '';
  position: absolute;
  inset: 0;
}

.job-details-link:focus-visible::after {
  outline: 2px solid $primary;
  outline-offset: -3px;
  border-radius: 12px;
}

@media (prefers-reduced-motion: reduce) {
  .job-card, .job-card::before { transition: none; }
  .job-card:hover, .job-card:focus-visible { transform: none; }
}

.head {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}

.avatar {
  width: 42px;
  height: 42px;
  flex-shrink: 0;
  border-radius: $radius-sm;
  display: grid;
  place-items: center;
  color: #fff;
  font-size: 18px;
  font-weight: 700;
}

.headline {
  flex: 1;
  min-width: 0;
}

.title {
  font-size: 15px;
  font-weight: 600;
  color: $ink;
  line-height: 1.4;
  transition: color 0.18s ease;
  @include ellipsis;
}

.company {
  margin-top: 5px;
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  color: $text-secondary;

  .icon {
    font-size: 13px;
    flex-shrink: 0;
  }

  .cname {
    @include ellipsis;
  }
}

.salary {
  flex-shrink: 0;
  font-size: 15px;
  font-weight: 700;
  color: $accent;
  white-space: nowrap;
}
.company-link { position: relative; z-index: 1; }
.company-link:hover { color: $accent; text-decoration: underline; }
.conditions:not(:empty) { display: flex; flex-wrap: wrap; gap: 5px 12px; margin-top: 12px; font-size: 12px; color: $text-secondary; }

.desc {
  margin-top: 12px;
  font-size: 13px;
  line-height: 1.65;
  color: $text-secondary;
  min-height: 42px;
  @include ellipsis-lines(2);
}

.foot {
  @include flex-between;
  align-items: flex-start;
  gap: 8px;
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px dashed $border;
}

.card-meta {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 6px;
  flex: none;
}

.time {
  flex-shrink: 0;
  font-size: 12px;
  color: $text-muted;
}
</style>
