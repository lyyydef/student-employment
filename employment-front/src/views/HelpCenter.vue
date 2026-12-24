<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowRight, Search } from '@element-plus/icons-vue'
import { aiAssistantOpen } from '@/composables/aiAssistantPanel'
import { http } from '@/utils/request'

interface Article {
  id: string
  title: string
  entry: string
  desktop: string | null
  mobile: string | null
  keywords: string[]
  steps: string[]
  notes: string[]
}
interface Section {
  id: string
  title: string
  articles: Article[]
}

const route = useRoute()
const mobile = computed(() => route.path.startsWith('/m/'))
const sections = ref<Section[]>([])
const query = ref('')
const loading = ref(true)
const failed = ref(false)
const groups = computed(() => {
  const terms = query.value.toLowerCase().replace(/怎么|如何|在哪里|在哪|能不能|请问/g, ' ')
    .split(/[\s？?，,。]+/).filter(Boolean)
  if (!terms.length) return sections.value
  return sections.value.map(section => ({
    ...section,
    articles: section.articles.filter(article => {
      const parts = [article.title, article.entry, ...article.keywords, ...article.steps, ...article.notes]
      const text = parts.join(' ').toLowerCase()
      return terms.every(term => text.includes(term))
    }),
  })).filter(section => section.articles.length > 0)
})
const found = computed(() => groups.value.reduce((count, section) => count + section.articles.length, 0))

function destination(article: Article) {
  return mobile.value ? article.mobile : article.desktop
}

async function jumpToHash() {
  if (!route.hash) return
  await nextTick()
  const el = document.getElementById(route.hash.slice(1))
  if (!el) return
  if (el instanceof HTMLDetailsElement) el.open = true
  el.scrollIntoView({ block: 'start' })
}

async function load() {
  loading.value = true
  failed.value = false
  try {
    sections.value = await http.get<Section[]>('/help', undefined, { silent: true })
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
  await jumpToHash()
}

watch(() => route.hash, jumpToHash)
onMounted(load)
</script>

<template>
  <div class="guide">
    <header class="guide-intro">
      <div class="guide-wrap">
        <div class="guide-title">
          <h1>帮助中心</h1>
          <button type="button" @click="aiAssistantOpen = true">问 AI 助手</button>
        </div>
        <p>查找校园直聘的功能入口，按步骤完成求职、招聘和账号操作。</p>
        <label class="guide-search">
          <Search aria-hidden="true" />
          <input v-model="query" type="search" aria-label="搜索帮助"
                 placeholder="搜索功能或问题，例如 PDF、职位审核、面试改期" />
        </label>
      </div>
    </header>

    <div class="guide-wrap guide-body">
      <p v-if="loading" role="status">正在加载指南…</p>
      <div v-else-if="failed" class="guide-state" role="alert">
        <p>帮助指南暂时未能加载，请重试。</p>
        <button type="button" @click="load">重新加载</button>
      </div>
      <template v-else>
        <nav class="guide-index" aria-label="帮助目录">
          <router-link v-for="section in groups" :key="section.id" :to="{ hash: '#' + section.id }"
                       :aria-current="route.hash === '#' + section.id ? 'location' : undefined">
            {{ section.title }}
          </router-link>
        </nav>

        <div class="guide-articles">
          <p v-if="query.trim()" class="guide-count" role="status">找到 {{ found }} 条指南</p>
          <div v-if="!found" class="guide-state">
            <p>没有找到相关内容，试试更短的关键词。</p>
            <button type="button" @click="query = ''">清除搜索</button>
          </div>
          <section v-for="section in groups" :id="section.id" :key="section.id" class="guide-section"
                   :aria-labelledby="section.id + '-heading'">
            <h2 :id="section.id + '-heading'">{{ section.title }}</h2>
            <details v-for="article in section.articles" :id="article.id" :key="article.id" class="guide-article">
              <summary>
                <span>{{ article.title }}</span>
                <ArrowRight aria-hidden="true" />
              </summary>
              <div class="guide-content">
                <p class="guide-entry"><strong>功能入口</strong> {{ article.entry }}</p>
                <ol>
                  <li v-for="(step, i) in article.steps" :key="i">{{ step }}</li>
                </ol>
                <ul v-if="article.notes.length" class="guide-notes">
                  <li v-for="(note, i) in article.notes" :key="i">{{ note }}</li>
                </ul>
                <router-link v-if="destination(article)" :to="destination(article)!" class="guide-link">
                  打开相关页面 <ArrowRight aria-hidden="true" />
                </router-link>
                <p v-else-if="mobile && article.desktop" class="guide-desktop">请在电脑浏览器完成这项操作。</p>
              </div>
            </details>
          </section>
        </div>
      </template>
    </div>
    <section id="about" class="guide-wrap about-project" aria-labelledby="about-heading">
      <h2 id="about-heading">关于校园直聘</h2>
      <p>© 2026 lyyydef · 大学生就业服务平台</p>
      <p>本项目按 GNU AGPL 第 3 版许可发布，不提供担保。你可以依照许可证使用、修改和再分发本项目。</p>
      <nav aria-label="开源项目">
        <a href="https://github.com/lyyydef/student-employment" target="_blank" rel="noopener noreferrer">获取项目源码 ↗</a>
        <a href="https://www.gnu.org/licenses/agpl-3.0.html" target="_blank" rel="noopener noreferrer">AGPL-3.0-only ↗</a>
      </nav>
    </section>
  </div>
</template>

<style scoped>
.about-project { border-top: 1px solid #ccd9e5; padding: 28px 0 70px; scroll-margin-top: 90px; }
.about-project h2 { font-size: 20px; margin: 0 0 12px; }
.about-project p { line-height: 1.7; margin: 6px 0; }
.about-project nav { display: flex; flex-wrap: wrap; gap: 8px 22px; }
.about-project a { color: #1656a1; text-decoration: underline; text-underline-offset: 4px; padding: 10px 0; }
.guide { background: var(--career-paper); color: var(--career-ink); }
.guide-wrap { width: min(calc(100% - 48px), 1112px); margin-inline: auto; }
.guide-intro {
  padding: 46px 0 38px;
  background: var(--career-night);
  color: #f9fbff;
  --career-focus: var(--career-highlight);
}
.guide-title { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 9px 16px; margin-bottom: 11px; }
.guide-intro h1 { margin: 0; font-size: clamp(32px, 5.3vw, 56px); line-height: 1.12; }
.guide-title button {
  min-height: 40px;
  padding-inline: 12px;
  border-radius: 8px;
  border: 1px solid #ffffff55;
  background: transparent;
  color: #f9fbff;
  cursor: pointer;
  font: inherit;
}
.guide-title button:hover { background: #ffffff15; }
.guide-intro p { margin: 0 0 25px; color: var(--career-on-night-muted); line-height: 1.6; }
.guide-search {
  max-width: 620px;
  display: flex;
  align-items: center;
  gap: 11px;
  min-height: 48px;
  padding: 0 14px;
  border: 1px solid #ffffff55;
  border-radius: 9px;
  background: #fff;
  color: var(--career-ink);
}
.guide-search input { width: 100%; min-width: 0; padding-block: 11px; border: 0; font: inherit; color: inherit; background: transparent; }
.guide-search svg { width: 18px; flex: 0 0 auto; }
.guide-search:focus-within { outline: 2px solid var(--career-highlight); outline-offset: 3px; }
.guide-search input:focus-visible { outline: none; }
.guide-body { display: grid; grid-template-columns: 198px minmax(0, 1fr); gap: 34px; padding-block: 34px 56px; }
.guide-index { position: sticky; top: 92px; align-self: start; display: grid; gap: 4px; }
.guide-index a { color: var(--career-ink); padding: 9px 12px; border-radius: 7px; font-weight: 600; }
.guide-index a:hover, .guide-index a[aria-current] { background: #fff; }
.guide-section, .guide-article { scroll-margin-top: 90px; }
.guide-section + .guide-section { margin-top: 30px; }
.guide-section h2 { margin: 0 0 13px; font-size: 22px; }
.guide-article { background: #fff; border: 1px solid var(--career-line); border-radius: 9px; margin-bottom: 9px; }
.guide-article summary { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 12px 16px; cursor: pointer; font-weight: 640; }
.guide-article summary::-webkit-details-marker { display: none; }
.guide-article summary:hover { background: var(--career-paper); border-radius: inherit; }
.guide-article summary svg, .guide-link svg { width: 16px; flex: 0 0 auto; }
.guide-article[open] summary svg { transform: rotate(90deg); }
.guide-content { margin-inline: 16px; padding: 12px 0 15px; border-top: 1px solid var(--career-line); line-height: 1.65; }
.guide-content ol, .guide-notes { padding-left: 1.5em; margin-block: 8px 11px; }
.guide-content ol { list-style-type: decimal; }
.guide-notes { list-style-type: disc; }
.guide-content li + li { margin-top: 4px; }
.guide-entry, .guide-desktop { margin: 0 0 7px; }
.guide-entry strong { margin-right: 7px; }
.guide-notes, .guide-desktop, .guide-count { color: var(--career-muted); }
.guide-count { margin: 0 0 15px; }
.guide-link { display: inline-flex; gap: 5px; align-items: center; font-weight: 650; color: var(--career-ink); text-decoration: underline; text-underline-offset: .17em; }
.guide-state { grid-column: 1 / -1; }
.guide-state button { border: 1px solid var(--career-line); color: var(--career-ink); background: #fff; padding: 6px 12px; border-radius: 6px; cursor: pointer; }
@media (max-width: 760px) {
  .guide-wrap { width: calc(100% - 32px); }
  .guide-intro { padding: 31px 0 27px; }
  .guide-body { grid-template-columns: minmax(0, 1fr); gap: 16px; padding-block: 19px 32px; }
  .guide-index { position: static; display: flex; gap: 4px 6px; flex-wrap: wrap; }
  .guide-index a { background: #fff; border: 1px solid var(--career-line); font-size: 13px; }
  .guide-section, .guide-article { scroll-margin-top: 12px; }
  .guide-article summary { min-height: 44px; }
}
</style>
