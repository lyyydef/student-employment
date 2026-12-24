<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, nextTick, ref, useId, watch } from 'vue'
import { ArrowDown, ArrowRight, Briefcase, CollectionTag, Search } from '@element-plus/icons-vue'
import { jobsApi, type JobSuggestion } from '@/api/job'
import { jobTagTypeLabel } from '@/utils/jobSearch'

const keyword = defineModel<string>({ required: true })
const emit = defineEmits<{
  search: [keyword: string]
  select: [suggestion: JobSuggestion]
}>()

const listId = useId()
const open = ref(false)
const completed = ref(false)
const options = ref<JobSuggestion[]>([])
const active = ref(-1)
const query = computed(() => keyword.value.trim())
const expanded = computed(() => open.value && query.value.length > 0 && completed.value)

watch([open, query], ([visible, term], _old, onCleanup) => {
  completed.value = false
  options.value = []
  active.value = -1
  if (!visible || !term) return

  const request = new AbortController()
  const timer = window.setTimeout(async () => {
    try {
      const result = await jobsApi.suggestions(term, request.signal)
      if (!request.signal.aborted) options.value = result
    } catch {
      // 自由关键词搜索在联想不可用时仍可使用。
    } finally {
      if (!request.signal.aborted) completed.value = true
    }
  }, 260)
  onCleanup(() => {
    window.clearTimeout(timer)
    request.abort()
  })
})

function submit() {
  open.value = false
  emit('search', query.value)
}

function select(option: JobSuggestion) {
  open.value = false
  emit('select', option)
}

function handleKeys(event: KeyboardEvent) {
  if (event.isComposing) return
  if (event.key === 'Escape' && open.value) {
    event.preventDefault()
    open.value = false
  }
  if (event.key === 'Enter' && expanded.value && options.value[active.value]) {
    event.preventDefault()
    select(options.value[active.value]!)
  }
  if ((event.key === 'ArrowDown' || event.key === 'ArrowUp') && query.value) {
    open.value = true
    const size = options.value.length
    if (!size) return
    event.preventDefault()
    const next = event.key === 'ArrowDown' ? active.value + 1 : active.value < 0 ? size - 1 : active.value - 1
    active.value = (next + size) % size
    void nextTick(() => document.getElementById(optionId(active.value))?.scrollIntoView({ block: 'nearest' }))
  }
}

function optionId(index: number) {
  return listId + '-' + index
}

function matchText(label: string) {
  const index = label.toLowerCase().indexOf(query.value.toLowerCase())
  if (index < 0) return [label, '', '']
  return [label.slice(0, index), label.slice(index, index + query.value.length), label.slice(index + query.value.length)]
}

function handleFocusOut(event: FocusEvent) {
  const form = event.currentTarget as HTMLElement
  const next = event.relatedTarget
  if (!(next instanceof Node) || !form.contains(next)) open.value = false
}
</script>

<template>
  <form class="job-search" role="search" aria-label="职位搜索"
        @submit.prevent="submit" @focusout="handleFocusOut">
    <div class="search-box">
      <Search class="search-glyph" aria-hidden="true" />
      <input
        v-model="keyword"
        type="search"
        role="combobox"
        aria-label="搜索职位、技能或专业"
        aria-autocomplete="list"
        :aria-controls="listId"
        :aria-expanded="expanded"
        :aria-activedescendant="expanded && active >= 0 ? optionId(active) : undefined"
        placeholder="搜索职位、技能或专业"
        maxlength="100"
        autocomplete="off"
        @focus="open = true"
        @input="open = true"
        @click="open = true"
        @keydown="handleKeys"
      />
      <button type="submit">搜索 <ArrowRight aria-hidden="true" /></button>
    </div>
    <Transition name="suggestions">
      <div v-show="expanded" class="suggestion-panel">
        <div v-if="options.length" class="suggestion-heading">
          <span>搜索联想</span>
          <span class="keyboard-hint"><ArrowDown aria-hidden="true" /> 方向键选择</span>
        </div>
        <ul :id="listId" role="listbox" aria-label="匹配的职位和标签">
          <li
            v-for="(option, index) in options"
            :id="optionId(index)"
            :key="optionId(index)"
            role="option"
            :aria-selected="active === index"
            class="suggestion"
            @mousedown.prevent
            @click="select(option)"
          >
            <component :is="option.type === 'JOB' ? Briefcase : CollectionTag" class="option-icon" aria-hidden="true" />
            <span class="option-label">{{ matchText(option.label)[0] }}<mark v-if="matchText(option.label)[1]">{{ matchText(option.label)[1] }}</mark>{{ matchText(option.label)[2] }}</span>
            <span class="option-type">{{ option.type === 'JOB' ? '职位' : jobTagTypeLabel[option.type] }}</span>
          </li>
        </ul>
        <p v-if="!options.length" class="suggestion-empty" role="status">暂无联想，仍可按回车搜索。</p>
      </div>
    </Transition>
  </form>
</template>

<style scoped>
.job-search { position: relative; z-index: 4; }
.search-box {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 5px 5px 5px 15px;
  background: #fff;
  color: var(--career-ink);
  border: 1px solid #fff;
  border-radius: 11px;
  box-shadow: 0 8px 35px #050a1740;
}
.search-box:focus-within { outline: 2px solid var(--career-highlight); outline-offset: 3px; }
.search-glyph { flex: none; width: 18px; height: 18px; color: var(--career-muted); }
.search-box input {
  flex: 1;
  min-width: 0;
  height: 40px;
  padding: 0;
  font: inherit;
  border: 0;
  outline: none;
  background: transparent;
  color: var(--career-ink);
}
.search-box input::placeholder { color: var(--career-muted); }
.search-box button {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 7px;
  min-height: 40px;
  padding: 0 13px;
  border: 0;
  border-radius: 7px;
  background: var(--primary);
  color: #fff;
  font: inherit;
  font-weight: 650;
  cursor: pointer;
}
.search-box button:hover { background: var(--primary-hover); }
.search-box button svg { width: 14px; height: 14px; }
.suggestion-panel {
  position: absolute;
  inset: calc(100% + 9px) 0 auto;
  overflow: hidden;
  padding: 6px;
  border: 1px solid var(--career-line);
  border-radius: 12px;
  background: #fff;
  color: var(--career-ink);
  box-shadow: 0 18px 48px #070e2355;
}
.suggestion-heading {
  display: flex;
  justify-content: space-between;
  padding: 8px 10px 6px;
  font-size: 12px;
  color: var(--career-muted);
}
.keyboard-hint { display: inline-flex; align-items: center; gap: 4px; }
.keyboard-hint svg { width: 11px; height: 11px; }
.suggestion-panel ul {
  max-height: min(330px, 43vh);
  overflow-y: auto;
  list-style: none;
}
.suggestion {
  display: flex;
  align-items: center;
  gap: 9px;
  min-height: 38px;
  padding: 6px 10px;
  border-radius: 7px;
  cursor: pointer;
}
.suggestion:hover, .suggestion[aria-selected=true] { background: var(--surface); }
.option-icon { width: 15px; height: 15px; flex: none; color: var(--career-muted); }
.option-label { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 14px; }
.option-label mark { background: transparent; color: var(--accent); font-weight: 750; }
.option-type { flex: none; padding: 2px 6px; border-radius: 4px; background: var(--career-paper); color: var(--career-muted); font-size: 11px; }
.suggestion-empty { margin: 8px 10px; color: var(--career-muted); font-size: 12px; }
@media (prefers-reduced-motion: no-preference) {
  .suggestions-enter-active, .suggestions-leave-active { transition: opacity .18s ease, transform .18s ease; }
  .suggestions-enter-from, .suggestions-leave-to { opacity: 0; transform: translateY(-5px) scale(.99); }
}
@media (pointer: coarse) {
  .keyboard-hint { display: none; }
}
</style>
